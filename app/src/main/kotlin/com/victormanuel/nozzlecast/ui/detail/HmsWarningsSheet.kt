package com.victormanuel.nozzlecast.ui.detail

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.core.model.HMSError
import com.victormanuel.nozzlecast.core.network.HmsCodeLookup
import com.victormanuel.nozzlecast.ui.theme.NCColor
import com.victormanuel.nozzlecast.ui.theme.accentColor
import com.victormanuel.nozzlecast.ui.theme.localizedCaption

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HmsWarningsSheet(
    printerName: String,
    errors: List<HMSError>,
    hmsLookup: HmsCodeLookup,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sorted = errors.sortedBy { it.level.ordinal }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = stringResource(R.string.hms_sheet_title, printerName),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = NCColor.TextPrimary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = NCColor.Divider)

            LazyColumn(modifier = Modifier.fillMaxWidth()) {
                items(sorted) { hms ->
                    HmsWarningRow(hms = hms, hmsLookup = hmsLookup)
                    HorizontalDivider(
                        color = NCColor.Divider,
                        modifier = Modifier.padding(start = 20.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun HmsWarningRow(
    hms: HMSError,
    hmsLookup: HmsCodeLookup,
) {
    val context = LocalContext.current
    val dashed = hms.dashedCode
    val hasDirectDescription = !hms.description.isNullOrBlank()

    val lookupState by produceState<Pair<Boolean, String?>>(
        initialValue = (!hasDirectDescription && dashed != null) to null,
        key1 = hms.fullCode,
    ) {
        if (!hasDirectDescription && dashed != null) {
            val resolved = hmsLookup.description(dashed)
            value = false to resolved
        } else {
            value = false to null
        }
    }

    val isLoading = lookupState.first
    val displayText = hms.description?.takeIf { it.isNotBlank() }
        ?: lookupState.second
        ?: hms.displayCode
    val levelColor = hms.level.accentColor()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = if (hms.level == HMSError.Level.NOTIFICATION) {
                    Icons.Filled.Info
                } else {
                    Icons.Filled.Warning
                },
                contentDescription = null,
                tint = levelColor,
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(16.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = hms.level.localizedCaption(),
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = levelColor,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = displayText,
                    fontSize = 14.sp,
                    color = NCColor.TextPrimary,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = hms.displayCode,
                    fontSize = 11.5.sp,
                    color = NCColor.TextTertiary,
                )
            }
            if (isLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = NCColor.AccentLight,
                )
            }
        }

        if (dashed != null) {
            TextButton(
                onClick = {
                    val intent = Intent(
                        Intent.ACTION_VIEW,
                        Uri.parse(HmsCodeLookup.wikiUrl(dashed)),
                    )
                    context.startActivity(intent)
                },
            ) {
                Text(
                    text = stringResource(R.string.hms_view_bambu_wiki),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NCColor.AccentLight,
                )
            }
        }
    }
}
