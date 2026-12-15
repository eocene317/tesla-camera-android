package com.teslacamera.android.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import com.teslacamera.android.model.TeslaClip
import com.teslacamera.android.model.TeslaEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ScanResult(
    val rootName: String,
    val clips: List<TeslaClip>,
    val scannedFileCount: Int,
)

/**
 * Fast SAF (Storage Access Framework) recursive directory scanner using DocumentsContract
 * cursors directly, avoiding the per-file Binder overhead of DocumentFile.listFiles().
 */
class TeslaCamScanner(private val context: Context) {

    suspend fun scanTree(treeUri: Uri): ScanResult = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val rootDocumentId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootName = queryDisplayName(treeUri, rootDocumentId) ?: "TeslaCam"

        val scannedEntries = mutableListOf<ScannedEntry>()
        val eventEntries = mutableListOf<ScannedEntry>()

        fun traverse(parentDocumentId: String, relativePrefix: String) {
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
                treeUri,
                parentDocumentId,
            )
            val projection = arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )

            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)

                while (cursor.moveToNext()) {
                    val docId = cursor.getString(idCol) ?: continue
                    val name = cursor.getString(nameCol) ?: continue
                    val mime = cursor.getString(mimeCol) ?: ""

                    // Skip macOS / hidden metadata entries
                    if (name.startsWith(".")) continue

                    val currentPath = "$relativePrefix/$name"
                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        traverse(docId, currentPath)
                    } else {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        val entry = ScannedEntry(
                            name = name,
                            uriString = docUri.toString(),
                            relativePath = currentPath,
                            relativeDir = "$relativePrefix/",
                        )
                        if (name.equals("event.json", ignoreCase = true)) {
                            eventEntries.add(entry)
                        } else if (name.endsWith(".mp4", ignoreCase = true)) {
                            scannedEntries.add(entry)
                        }
                    }
                }
            }
        }

        traverse(rootDocumentId, "")

        val events = mutableListOf<TeslaEvent>()
        for (eventEntry in eventEntries) {
            val text = runCatching {
                resolver.openInputStream(Uri.parse(eventEntry.uriString))?.bufferedReader()?.use {
                    it.readText()
                }
            }.getOrNull()
            if (!text.isNullOrBlank()) {
                TeslaCamParser.parseEventJson(text, relativeDir = eventEntry.relativeDir)?.let {
                    events.add(it)
                }
            }
        }

        val clips = TeslaCamParser.buildClips(scannedEntries, events)
        ScanResult(
            rootName = rootName,
            clips = clips,
            scannedFileCount = scannedEntries.size,
        )
    }

    private fun queryDisplayName(treeUri: Uri, documentId: String): String? {
        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, documentId)
        return runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }
}
