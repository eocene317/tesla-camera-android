package com.teslacamera.android.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.teslacamera.android.model.CameraAngle
import com.teslacamera.android.model.ExportStatus
import com.teslacamera.android.model.PlayerLayoutMode
import com.teslacamera.android.ui.components.ClipListPane
import com.teslacamera.android.ui.components.ExportTasksDialog
import com.teslacamera.android.ui.components.ExportVideoDialog
import com.teslacamera.android.ui.components.PlayerPane
import com.teslacamera.android.ui.components.UpdateDialog
import com.teslacamera.android.ui.theme.TeslaBorder
import com.teslacamera.android.ui.theme.TeslaDarkBackground
import com.teslacamera.android.ui.theme.TeslaDarkSurface
import com.teslacamera.android.ui.theme.TeslaRed
import com.teslacamera.android.ui.theme.TeslaTextSecondary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TeslaCameraApp(
    viewModel: MainViewModel,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val playbackState by viewModel.playbackState.collectAsStateWithLifecycle()
    val exportTasks by viewModel.exportTasks.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showExportDialog by remember { mutableStateOf(false) }
    var showTasksDialog by remember { mutableStateOf(false) }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                viewModel.onHostPaused()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val teslaCamDirPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            viewModel.onTeslaCamDirectoryPicked(uri)
        }
    }

    val exportDirPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            viewModel.onExportDirectoryPicked(uri)
        }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { /* Permission result handled gracefully by VideoExportManager */ }

    LaunchedEffect(uiState.snackbarMessage) {
        val msg = uiState.snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearMessage()
    }

    val inProgressCount = exportTasks.count { it.status == ExportStatus.IN_PROGRESS }

    Scaffold(
        containerColor = TeslaDarkBackground,
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = TeslaDarkSurface,
                    titleContentColor = Color.White,
                    actionIconContentColor = Color.White,
                ),
                title = {
                    Column {
                        Text(
                            text = "Tesla Camera",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                        val subtitle = uiState.rootFolderName?.let {
                            "$it · ${uiState.allClips.size} 组片段"
                        } ?: "特斯拉行车记录仪四路播放器"
                        Text(
                            text = subtitle,
                            fontSize = 11.sp,
                            color = TeslaTextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { teslaCamDirPicker.launch(null) }) {
                        Icon(
                            imageVector = Icons.Default.FolderOpen,
                            contentDescription = "选择 TeslaCam 目录",
                        )
                    }
                    if (uiState.rootFolderName != null) {
                        IconButton(onClick = { viewModel.refreshCurrentDirectory() }) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "刷新目录",
                            )
                        }
                    }
                    if (uiState.selectedClip != null) {
                        IconButton(onClick = { viewModel.toggleLayoutMode() }) {
                            Icon(
                                imageVector = if (uiState.layoutMode == PlayerLayoutMode.PIP) {
                                    Icons.Default.GridView
                                } else {
                                    Icons.Default.PictureInPictureAlt
                                },
                                contentDescription = "切换播放布局",
                            )
                        }
                        IconButton(onClick = { showExportDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "导出带时间码视频",
                            )
                        }
                    }
                    if (exportTasks.isNotEmpty()) {
                        IconButton(onClick = { showTasksDialog = true }) {
                            BadgedBox(
                                badge = {
                                    if (inProgressCount > 0) {
                                        Badge(containerColor = TeslaRed, contentColor = Color.White) {
                                            Text(
                                                text = if (inProgressCount > 99) "99+" else "$inProgressCount",
                                                fontSize = 10.sp,
                                            )
                                        }
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.TaskAlt,
                                    contentDescription = "导出任务列表",
                                )
                            }
                        }
                    }
                    IconButton(onClick = { viewModel.openUpdateDialog() }) {
                        if (uiState.isCheckingUpdate) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp),
                            )
                        } else {
                            BadgedBox(
                                badge = {
                                    if (uiState.availableUpdate != null) {
                                        Badge(containerColor = TeslaRed)
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SystemUpdate,
                                    contentDescription = "检查更新",
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(TeslaDarkBackground)
                .onPreviewKeyEvent { keyEvent ->
                    if (keyEvent.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                    when (keyEvent.key) {
                        Key.Spacebar -> {
                            viewModel.playerController.togglePlayPause()
                            true
                        }
                        Key.W -> {
                            viewModel.playerController.selectCamera(CameraAngle.FRONT)
                            true
                        }
                        Key.S -> {
                            viewModel.playerController.selectCamera(CameraAngle.BACK)
                            true
                        }
                        Key.A -> {
                            viewModel.playerController.selectCamera(CameraAngle.LEFT)
                            true
                        }
                        Key.D -> {
                            viewModel.playerController.selectCamera(CameraAngle.RIGHT)
                            true
                        }
                        else -> false
                    }
                },
        ) {
            val isWideScreen = maxWidth >= 720.dp

            if (isWideScreen) {
                // Desktop / Tablet / Landscape split layout (matching Mario34/tesla-camera app.tsx)
                Row(modifier = Modifier.fillMaxSize()) {
                    ClipListPane(
                        allClips = uiState.allClips,
                        filteredClips = uiState.filteredClips,
                        selectedFilter = uiState.filterType,
                        selectedClipId = uiState.selectedClip?.id,
                        trimSelection = uiState.trimSelection,
                        isScanning = uiState.isScanning,
                        onSelectFilter = viewModel::selectFilter,
                        onSelectClip = viewModel::selectClip,
                        modifier = Modifier
                            .width(320.dp)
                            .fillMaxHeight(),
                    )
                    VerticalDivider(color = TeslaBorder)
                    PlayerPane(
                        clip = uiState.selectedClip,
                        playbackState = playbackState,
                        trimSelection = uiState.trimSelection,
                        layoutMode = uiState.layoutMode,
                        playerController = viewModel.playerController,
                        onPickDirectory = { teslaCamDirPicker.launch(null) },
                        onMarkTrimStart = viewModel::markTrimStartAtCurrentPosition,
                        onMarkTrimEnd = viewModel::markTrimEndAtCurrentPosition,
                        onClearTrim = viewModel::clearTrimSelection,
                        onOpenExport = { showExportDialog = true },
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            } else {
                // Portrait phone layout: Player on top, Filter tabs + Clip list below
                Column(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.46f),
                    ) {
                        PlayerPane(
                            clip = uiState.selectedClip,
                            playbackState = playbackState,
                            trimSelection = uiState.trimSelection,
                            layoutMode = uiState.layoutMode,
                            playerController = viewModel.playerController,
                            onPickDirectory = { teslaCamDirPicker.launch(null) },
                            onMarkTrimStart = viewModel::markTrimStartAtCurrentPosition,
                            onMarkTrimEnd = viewModel::markTrimEndAtCurrentPosition,
                            onClearTrim = viewModel::clearTrimSelection,
                            onOpenExport = { showExportDialog = true },
                        )
                    }
                    HorizontalDivider(color = TeslaBorder)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.54f),
                    ) {
                        ClipListPane(
                            allClips = uiState.allClips,
                            filteredClips = uiState.filteredClips,
                            selectedFilter = uiState.filterType,
                            selectedClipId = uiState.selectedClip?.id,
                            trimSelection = uiState.trimSelection,
                            isScanning = uiState.isScanning,
                            onSelectFilter = viewModel::selectFilter,
                            onSelectClip = viewModel::selectClip,
                        )
                    }
                }
            }
        }
    }

    val currentClip = uiState.selectedClip
    if (showExportDialog && currentClip != null) {
        ExportVideoDialog(
            clip = currentClip,
            allClips = uiState.allClips,
            initialCamera = playbackState.activeCamera,
            currentPositionMs = playbackState.currentPositionMs,
            clipDurationMs = playbackState.durationMs,
            trimSelection = uiState.trimSelection,
            initialBitratePreset = uiState.exportBitratePreset,
            initialCustomBitrateMbps = uiState.exportCustomBitrateMbps,
            initialCodec = uiState.exportVideoCodec,
            exportDirLabel = uiState.exportDirLabel,
            hasCustomExportDir = uiState.exportDirUriString != null,
            ffmpegPath = uiState.ffmpegPath,
            ffmpegSourceRoot = uiState.ffmpegSourceRoot,
            ffmpegExportPath = uiState.ffmpegExportPath,
            ffmpegCrf = uiState.ffmpegCrf,
            onUpdateSingleClipTrim = viewModel::updateSingleClipTrim,
            onUpdateEncodingConfig = viewModel::updateExportEncodingConfig,
            onPickExportDir = { exportDirPicker.launch(null) },
            onResetExportDir = { viewModel.resetExportDirectoryToDefault() },
            onConfirmSegmentExport = { segments, camera, encodingConfig ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                val started = viewModel.startSegmentExport(
                    segments = segments,
                    camera = camera,
                    encodingConfig = encodingConfig,
                )
                if (started) {
                    showExportDialog = false
                }
            },
            onConfirmNativeExport = { clips, camera, startMs, endMs, encodingConfig ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                val started = viewModel.startRangeExport(
                    clips = clips,
                    camera = camera,
                    firstClipStartMs = startMs,
                    lastClipEndMs = endMs,
                    encodingConfig = encodingConfig,
                )
                if (started) {
                    showExportDialog = false
                }
            },
            onUpdateFfmpegConfig = viewModel::updateFfmpegConfig,
            onCopySuccess = { viewModel.showMessage("已复制 FFmpeg 命令到剪贴板") },
            onDismiss = { showExportDialog = false },
        )
    }

    if (showTasksDialog) {
        ExportTasksDialog(
            tasks = exportTasks,
            onDismiss = { showTasksDialog = false },
        )
    }

    val updateRelease = uiState.availableUpdate
    if (uiState.showUpdateDialog && updateRelease != null) {
        UpdateDialog(
            release = updateRelease,
            onIgnoreVersion = viewModel::ignoreCurrentUpdate,
            onDismiss = viewModel::dismissUpdateDialog,
        )
    }
}
