package com.teslacamera.android.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslacamera.android.BuildConfig
import com.teslacamera.android.model.AppReleaseInfo
import com.teslacamera.android.ui.theme.TeslaBorder
import com.teslacamera.android.ui.theme.TeslaDarkBackground
import com.teslacamera.android.ui.theme.TeslaDarkSurface
import com.teslacamera.android.ui.theme.TeslaRed
import com.teslacamera.android.ui.theme.TeslaTextSecondary
import com.teslacamera.android.update.AppUpdateChecker

@Composable
fun UpdateDialog(
    release: AppReleaseInfo,
    onIgnoreVersion: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current

    fun openUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = TeslaDarkSurface,
        icon = {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = null,
                tint = TeslaRed,
                modifier = Modifier.size(28.dp),
            )
        },
        title = {
            Text(
                text = "发现新版本 ${release.tagName}",
                color = Color.White,
                fontWeight = FontWeight.SemiBold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = TeslaDarkBackground,
                    border = BorderStroke(1.dp, TeslaBorder),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "当前版本：v${BuildConfig.VERSION_NAME}  →  最新版本：${release.tagName}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                        if (!release.apkFileName.isNullOrBlank()) {
                            val sizeStr = AppUpdateChecker.formatFileSize(release.apkSizeBytes)
                            Text(
                                text = buildString {
                                    append("安装包：${release.apkFileName}")
                                    if (sizeStr.isNotBlank()) append(" ($sizeStr)")
                                },
                                color = TeslaTextSecondary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }

                if (release.releaseNotes.isNotBlank()) {
                    Text(
                        text = "更新说明",
                        color = TeslaTextSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        text = release.releaseNotes,
                        color = Color.White.copy(alpha = 0.9f),
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = { openUrl(release.htmlUrl) },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Release 页面", fontSize = 11.sp)
                    }
                    TextButton(onClick = onIgnoreVersion) {
                        Text("忽略此版", fontSize = 11.sp, color = TeslaTextSecondary)
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("稍后")
            }
        },
        confirmButton = {
            val targetUrl = release.apkDownloadUrl ?: release.htmlUrl
            Button(
                onClick = {
                    openUrl(targetUrl)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = TeslaRed),
            ) {
                Icon(
                    imageVector = Icons.Default.Download,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (release.apkDownloadUrl != null) "下载 APK" else "前往更新")
            }
        },
    )
}
