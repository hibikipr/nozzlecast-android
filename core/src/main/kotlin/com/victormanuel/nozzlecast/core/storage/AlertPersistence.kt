package com.victormanuel.nozzlecast.core.storage

import com.victormanuel.nozzlecast.core.model.AlertFeedState
import java.util.concurrent.ConcurrentHashMap

interface AlertPersistence {
    fun loadState(): AlertFeedState
    fun saveState(state: AlertFeedState)
    fun saveImage(entryId: String, bytes: ByteArray)
    fun loadImage(entryId: String): ByteArray?
    fun deleteImage(entryId: String)
    fun clearImages()
}

class InMemoryAlertPersistence(
    initialState: AlertFeedState = AlertFeedState(),
) : AlertPersistence {
    @Volatile
    private var state: AlertFeedState = initialState
    private val images = ConcurrentHashMap<String, ByteArray>()

    override fun loadState(): AlertFeedState = state

    override fun saveState(state: AlertFeedState) {
        this.state = state
    }

    override fun saveImage(entryId: String, bytes: ByteArray) {
        images[entryId] = bytes.copyOf()
    }

    override fun loadImage(entryId: String): ByteArray? = images[entryId]?.copyOf()

    override fun deleteImage(entryId: String) {
        images.remove(entryId)
    }

    override fun clearImages() {
        images.clear()
    }
}
