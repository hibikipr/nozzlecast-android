package com.victormanuel.nozzlecast.label

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import com.victormanuel.nozzlecast.core.katasymbol.KatasymbolBle
import com.victormanuel.nozzlecast.core.niimbot.NiimbotBle
import com.victormanuel.nozzlecast.core.katasymbol.KatasymbolLink
import com.victormanuel.nozzlecast.core.katasymbol.KatasymbolLinkTimeout
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

/** A KATASYMBOL / Supvan printer found while scanning. [address] is the Bluetooth MAC the app saves to reconnect. */
data class DiscoveredKatasymbol(val address: String, val name: String, val rssi: Int)

/**
 * Android BLE transport for a KATASYMBOL / Supvan printer: scans for one, connects, finds the vendor service
 * from [KatasymbolBle.services], and exposes it as a
 * [KatasymbolLink]. Needs the BLUETOOTH_SCAN and BLUETOOTH_CONNECT runtime permissions, which the UI
 * requests first. The link is opened for each print and closed after it, because a label printer is idle
 * almost all the time and holding a link open drains its battery. Not covered by unit tests: it talks to
 * the Bluetooth stack.
 */
@SuppressLint("MissingPermission")
class KatasymbolBleClient(context: Context, private val trace: (String) -> Unit = {}) : KatasymbolLink {
    private val appContext = context.applicationContext
    private val adapter: BluetoothAdapter? =
        (appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private var gatt: BluetoothGatt? = null
    private var characteristic: BluetoothGattCharacteristic? = null
    private var maxWrite = 20
    private var writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
    private var notifyCharacteristic: BluetoothGattCharacteristic? = null
    private val incoming = Channel<ByteArray>(Channel.UNLIMITED)
    private var connectWaiter: CompletableDeferred<Unit>? = null
    private var servicesWaiter: CompletableDeferred<Unit>? = null
    private var mtuWaiter: CompletableDeferred<Unit>? = null
    private var descriptorWaiter: CompletableDeferred<Unit>? = null
    private var writeWaiter: CompletableDeferred<Int>? = null

    private fun requireAdapter(): BluetoothAdapter {
        val a = adapter ?: throw LabelPrinterBluetoothException("This device has no Bluetooth.")
        if (!a.isEnabled) throw LabelPrinterBluetoothException("Bluetooth is turned off.")
        return a
    }

    /** Scans for [durationMs] and returns every device with a KATASYMBOL / Supvan name (or every named device with [includeAll]). */
    suspend fun scan(durationMs: Long = 6_000, includeAll: Boolean = false): List<DiscoveredKatasymbol> {
        val scanner = requireAdapter().bluetoothLeScanner ?: throw LabelPrinterBluetoothException("Bluetooth scanning isn't available.")
        val found = LinkedHashMap<String, DiscoveredKatasymbol>()
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name
                if (includeAll && !name.isNullOrBlank() || KatasymbolBle.looksLikeKatasymbol(name)) {
                    found[result.device.address] = DiscoveredKatasymbol(result.device.address, name ?: "KATASYMBOL printer", result.rssi)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                trace("scan failed: $errorCode")
            }
        }
        try {
            scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        } catch (e: SecurityException) {
            throw LabelPrinterBluetoothException("Nearby devices permission is needed to find the printer.")
        }
        try {
            delay(durationMs)
        } finally {
            scanner.stopScan(callback)
        }
        return found.values.sortedByDescending { it.rssi }
    }

    /** Opens the link; returns when it is ready for [write] and [receive]. */
    suspend fun connect(address: String, timeoutMs: Long = 15_000) {
        val device: BluetoothDevice = try {
            requireAdapter().getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            throw LabelPrinterBluetoothException("That printer's saved address isn't valid. Choose the printer again.")
        }
        disconnect()
        connectWaiter = CompletableDeferred()
        servicesWaiter = CompletableDeferred()
        mtuWaiter = CompletableDeferred()
        descriptorWaiter = CompletableDeferred()
        var stage = "connecting"
        try {
            withTimeout(timeoutMs) {
                trace("connecting to $address")
                gatt = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
                    ?: throw LabelPrinterBluetoothException("Couldn't start the Bluetooth connection.")
                connectWaiter!!.await()
                stage = "discovering services"
                gatt!!.discoverServices()
                servicesWaiter!!.await()
                stage = "looking for the print characteristic"
                characteristic = findCharacteristic(gatt!!)
                    ?: throw LabelPrinterBluetoothException("This Bluetooth device doesn't look like a supported label printer.")
                stage = "negotiating the packet size"
                if (gatt!!.requestMtu(247)) {
                    withTimeoutOrNull(2_000) { mtuWaiter!!.await() }
                }
                stage = "turning on notifications"
                enableNotifications(gatt!!, notifyCharacteristic ?: characteristic!!)
                descriptorWaiter!!.await()
                trace("link ready, max write $maxWrite bytes")
            }
        } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
            disconnect()
            throw LabelPrinterBluetoothException("Timed out while $stage. Is the printer on and in range?")
        } catch (e: Exception) {
            disconnect()
            throw e
        } catch (e: SecurityException) {
            disconnect()
            throw LabelPrinterBluetoothException("Nearby devices permission is needed to connect to the printer.")
        }
    }

    fun disconnect() {
        gatt?.let {
            try {
                it.disconnect()
                it.close()
            } catch (_: SecurityException) {
            }
        }
        gatt = null
        characteristic = null
        notifyCharacteristic = null
        maxWrite = 20
        connectWaiter?.cancel()
        servicesWaiter?.cancel()
        mtuWaiter?.cancel()
        descriptorWaiter?.cancel()
        writeWaiter?.cancel()
        while (incoming.tryReceive().isSuccess) { /* drop stale notifications */ }
    }

    override suspend fun write(bytes: ByteArray) {
        val g = gatt
        val c = characteristic
        if (g == null || c == null) throw LabelPrinterBluetoothException("The printer isn't connected.")
        // A write-without-response longer than the link's limit is truncated, so cut the frame up first.
        for (chunk in NiimbotBle.chunks(bytes, maxWrite)) {
            val waiter = CompletableDeferred<Int>()
            writeWaiter = waiter
            val type = writeType
            val started = if (Build.VERSION.SDK_INT >= 33) {
                g.writeCharacteristic(c, chunk, type) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                run {
                    c.writeType = type
                    c.value = chunk
                    g.writeCharacteristic(c)
                }
            }
            if (!started) throw LabelPrinterBluetoothException("The printer didn't accept the data. Try again.")
            val status = withTimeoutOrNull(3_000) { waiter.await() }
                ?: throw LabelPrinterBluetoothException("The printer stopped responding while sending the label.")
            if (status != BluetoothGatt.GATT_SUCCESS) throw LabelPrinterBluetoothException("Bluetooth write failed (status $status).")
        }
    }

    override suspend fun discardPending() {
        while (incoming.tryReceive().isSuccess) { /* drop */ }
    }

    override suspend fun receive(timeoutMs: Long): ByteArray {
        val chunk = withTimeoutOrNull(timeoutMs.coerceAtLeast(0)) { incoming.receive() } ?: throw KatasymbolLinkTimeout()
        // An empty chunk is the disconnect marker from the callback.
        if (chunk.isEmpty()) throw LabelPrinterBluetoothException("The printer disconnected.")
        return chunk
    }

    /**
     * The vendor services the Supvan apps know, in the order they are tried ([KatasymbolBle.services]).
     * Which one an E11 offers is unconfirmed, so every service and characteristic is traced.
     */
    private fun findCharacteristic(g: BluetoothGatt): BluetoothGattCharacteristic? {
        for (service in g.services) {
            trace("service ${service.uuid}: " + service.characteristics.joinToString { "${it.uuid} props ${it.properties}" })
        }
        fun matches(uuid: UUID, wanted: String) = uuid == UUID.fromString(KatasymbolBle.fullUuid(wanted))
        for (known in KatasymbolBle.services) {
            val service = g.services.firstOrNull { matches(it.uuid, known.service) } ?: continue
            val write = service.characteristics.firstOrNull { matches(it.uuid, known.write) } ?: continue
            val notify = service.characteristics.firstOrNull { matches(it.uuid, known.notify) } ?: continue
            trace("using service ${service.uuid}")
            writeType = if (write.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) {
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            } else {
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            }
            notifyCharacteristic = notify
            return write
        }
        return null
    }

    private fun enableNotifications(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
        g.setCharacteristicNotification(c, true)
        val descriptor = c.getDescriptor(CCCD)
        if (descriptor == null) {
            descriptorWaiter?.complete(Unit)
            return
        }
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeDescriptor(descriptor, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        } else {
            @Suppress("DEPRECATION")
            run {
                descriptor.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(descriptor)
            }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                connectWaiter?.complete(Unit)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                val failure = LabelPrinterBluetoothException("The printer disconnected (status $status).")
                connectWaiter?.completeExceptionally(failure)
                servicesWaiter?.completeExceptionally(failure)
                descriptorWaiter?.completeExceptionally(failure)
                writeWaiter?.completeExceptionally(failure)
                incoming.trySend(ByteArray(0)) // disconnect marker: wakes a pending receive
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) servicesWaiter?.complete(Unit)
            else servicesWaiter?.completeExceptionally(LabelPrinterBluetoothException("Service discovery failed ($status)."))
        }

        override fun onMtuChanged(g: BluetoothGatt, mtu: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) maxWrite = (mtu - 3).coerceAtLeast(20)
            mtuWaiter?.complete(Unit)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) descriptorWaiter?.complete(Unit)
            else descriptorWaiter?.completeExceptionally(LabelPrinterBluetoothException("Couldn't turn on printer notifications ($status)."))
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeWaiter?.complete(status)
        }

        @Deprecated("Used below API 33")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            c.value?.let { if (it.isNotEmpty()) incoming.trySend(it.copyOf()) }
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (value.isNotEmpty()) incoming.trySend(value.copyOf())
        }
    }

    private companion object {
        /** Client Characteristic Configuration descriptor. */
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
