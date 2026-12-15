package com.teslacamera.android.data

import android.content.Context
import com.teslacamera.android.model.CameraAngle

class AppPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var teslaCamTreeUri: String?
        get() = prefs.getString(KEY_TESLA_CAM_TREE_URI, null)
        set(value) = prefs.edit().putString(KEY_TESLA_CAM_TREE_URI, value).apply()

    var exportTreeUri: String?
        get() = prefs.getString(KEY_EXPORT_TREE_URI, null)
        set(value) = prefs.edit().putString(KEY_EXPORT_TREE_URI, value).apply()

    var exportDirLabel: String
        get() = prefs.getString(KEY_EXPORT_DIR_LABEL, DEFAULT_EXPORT_LABEL) ?: DEFAULT_EXPORT_LABEL
        set(value) = prefs.edit().putString(KEY_EXPORT_DIR_LABEL, value).apply()

    var preferredExportCamera: CameraAngle
        get() = CameraAngle.fromShortCode(prefs.getString(KEY_EXPORT_CAMERA, CameraAngle.FRONT.shortCode))
        set(value) = prefs.edit().putString(KEY_EXPORT_CAMERA, value.shortCode).apply()

    var ffmpegPath: String
        get() = prefs.getString(KEY_FFMPEG_PATH, "ffmpeg") ?: "ffmpeg"
        set(value) = prefs.edit().putString(KEY_FFMPEG_PATH, value).apply()

    var ffmpegSourceRoot: String
        get() = prefs.getString(KEY_FFMPEG_SOURCE_ROOT, "") ?: ""
        set(value) = prefs.edit().putString(KEY_FFMPEG_SOURCE_ROOT, value).apply()

    var ffmpegExportPath: String
        get() = prefs.getString(KEY_FFMPEG_EXPORT_PATH, "") ?: ""
        set(value) = prefs.edit().putString(KEY_FFMPEG_EXPORT_PATH, value).apply()

    companion object {
        private const val PREFS_NAME = "tesla_camera_prefs"
        private const val KEY_TESLA_CAM_TREE_URI = "tesla_cam_tree_uri"
        private const val KEY_EXPORT_TREE_URI = "export_tree_uri"
        private const val KEY_EXPORT_DIR_LABEL = "export_dir_label"
        private const val KEY_EXPORT_CAMERA = "export_camera"
        private const val KEY_FFMPEG_PATH = "ffmpeg_path"
        private const val KEY_FFMPEG_SOURCE_ROOT = "ffmpeg_source_root"
        private const val KEY_FFMPEG_EXPORT_PATH = "ffmpeg_export_path"
        const val DEFAULT_EXPORT_LABEL = "系统相册 Movies/TeslaCamera"
    }
}
