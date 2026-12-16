package com.teslacamera.android.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.teslacamera.android.data.TeslaCamParser
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.ClipType
import com.teslacamera.android.model.TeslaClip
import com.teslacamera.android.model.TrimSelection
import com.teslacamera.android.ui.theme.TeslaBorder
import com.teslacamera.android.ui.theme.TeslaDarkBackground
import com.teslacamera.android.ui.theme.TeslaDarkSurface
import com.teslacamera.android.ui.theme.TeslaDarkSurfaceVariant
import com.teslacamera.android.ui.theme.TeslaRed
import com.teslacamera.android.ui.theme.TeslaTextPrimary
import com.teslacamera.android.ui.theme.TeslaTextSecondary

@Composable
fun ClipListPane(
    allClips: List<TeslaClip>,
    filteredClips: List<TeslaClip>,
    selectedFilter: ClipType,
    selectedClipId: String?,
    trimSelection: TrimSelection,
    isScanning: Boolean,
    onSelectFilter: (ClipType) -> Unit,
    onSelectClip: (TeslaClip) -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabs = ClipType.entries
    val selectedTabIndex = tabs.indexOf(selectedFilter).coerceAtLeast(0)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(TeslaDarkSurface),
    ) {
        TabRow(
            selectedTabIndex = selectedTabIndex,
            containerColor = TeslaDarkSurface,
            contentColor = Color.White,
            indicator = { tabPositions ->
                if (selectedTabIndex < tabPositions.size) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedTabIndex]),
                        color = TeslaRed,
                    )
                }
            },
            divider = { HorizontalDivider(color = TeslaBorder) },
        ) {
            tabs.forEach { tab ->
                val count = if (tab == ClipType.ALL) {
                    allClips.size
                } else {
                    allClips.count { it.type == tab }
                }
                val isSelected = tab == selectedFilter
                Tab(
                    selected = isSelected,
                    onClick = { onSelectFilter(tab) },
                    text = {
                        Text(
                            text = if (count > 0) "${tab.label}($count)" else tab.label,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (isSelected) Color.White else TeslaTextSecondary,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                )
            }
        }

        when {
            isScanning -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(
                            color = TeslaRed,
                            strokeWidth = 2.5.dp,
                            modifier = Modifier.size(30.dp),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "正在扫描 TeslaCam 目录...",
                            color = TeslaTextSecondary,
                            fontSize = 13.sp,
                        )
                    }
                }
            }

            filteredClips.isEmpty() -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "暂无数据",
                        color = TeslaTextSecondary,
                        fontSize = 14.sp,
                    )
                }
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(filteredClips, key = { it.id }) { clip ->
                        val isActive = clip.id == selectedClipId
                        ClipListItem(
                            clip = clip,
                            isActive = isActive,
                            startOffsetMs = if (trimSelection.start?.clipId == clip.id) trimSelection.start.offsetMs else null,
                            endOffsetMs = if (trimSelection.end?.clipId == clip.id) trimSelection.end.offsetMs else null,
                            onClick = { onSelectClip(clip) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClipListItem(
    clip: TeslaClip,
    isActive: Boolean,
    startOffsetMs: Long?,
    endOffsetMs: Long?,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (isActive) TeslaRed.copy(alpha = 0.14f) else TeslaDarkBackground,
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) TeslaRed else TeslaBorder,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Default.Videocam,
                contentDescription = null,
                tint = if (isActive) TeslaRed else TeslaTextSecondary,
                modifier = Modifier.size(20.dp),
            )

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = clip.title,
                    color = if (isActive) TeslaRed else TeslaTextPrimary,
                    fontSize = 13.sp,
                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (clip.type != ClipType.ALL) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(TeslaDarkSurfaceVariant)
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = clip.type.label,
                                color = TeslaTextSecondary,
                                fontSize = 10.sp,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        CameraAngle.entries.forEach { angle ->
                            val present = clip.fileFor(angle) != null
                            Text(
                                text = angle.label,
                                fontSize = 10.sp,
                                color = if (present) TeslaTextPrimary.copy(alpha = 0.78f) else TeslaTextSecondary.copy(alpha = 0.25f),
                            )
                        }
                    }
                    if (startOffsetMs != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF1D4ED8))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "起点 ${TeslaCamParser.formatDuration(startOffsetMs)}",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                    if (endOffsetMs != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color(0xFF0E7490))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text(
                                text = "终点 ${TeslaCamParser.formatDuration(endOffsetMs)}",
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }

            // Red event dot indicator (matching Mario34/tesla-camera Badge color="danger")
            if (clip.event != null) {
                Icon(
                    imageVector = Icons.Default.FiberManualRecord,
                    contentDescription = "事件触发片段",
                    tint = TeslaRed,
                    modifier = Modifier.size(10.dp),
                )
            }
        }
    }
}
