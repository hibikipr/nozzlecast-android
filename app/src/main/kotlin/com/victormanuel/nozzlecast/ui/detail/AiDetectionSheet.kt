package com.victormanuel.nozzlecast.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.victormanuel.nozzlecast.R
import com.victormanuel.nozzlecast.ui.theme.NCColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiDetectionSheet(
    printerName: String,
    isMonitoring: Boolean,
    lastError: String?,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NCColor.SheetBackground,
        contentColor = NCColor.TextPrimary,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = stringResource(R.string.ai_sheet_title, printerName),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                color = NCColor.TextPrimary,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.ai_status_label),
                    fontSize = 14.sp,
                    color = NCColor.TextSecondary,
                )
                Text(
                    text = if (isMonitoring) stringResource(R.string.ai_status_monitoring) else stringResource(R.string.ai_status_idle),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isMonitoring) NCColor.StatusPrinting else NCColor.TextPrimary,
                )
            }

            Text(
                text = if (isMonitoring) {
                    stringResource(R.string.ai_desc_monitoring)
                } else {
                    stringResource(R.string.ai_desc_idle)
                },
                fontSize = 13.sp,
                color = NCColor.TextTertiary,
            )

            if (!lastError.isNullOrBlank()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(NCColor.StatusError.copy(alpha = 0.12f))
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Warning,
                        contentDescription = null,
                        tint = NCColor.StatusError,
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(16.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.ai_last_error),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NCColor.StatusError,
                        )
                        Text(
                            text = lastError,
                            fontSize = 12.5.sp,
                            color = NCColor.TextSecondary,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
