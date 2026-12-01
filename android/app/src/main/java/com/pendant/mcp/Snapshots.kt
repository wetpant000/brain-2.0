package com.pendant.mcp

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.io.File

/**
 * Snapshots kept in the app: every photo the pendant takes is saved here, encrypted with the Android
 * Keystore key, in app-private storage. Unlike the hub's copy (deleted after 24 h), these stay until you
 * delete them or panic-wipe. You can also export one to the phone's gallery.
 */
class SnapshotStore(private val dir: File) {
    internal var encrypt: (ByteArray) -> ByteArray = Crypto::encrypt
    internal var decrypt: (ByteArray) -> ByteArray = Crypto::decrypt
    val ids = mutableStateListOf<String>() // newest first
    private val cache = mutableMapOf<String, ImageBitmap?>()

    init {
        dir.mkdirs()
        dir.listFiles { f -> f.name.endsWith(".jpg.enc") }?.sortedByDescending { it.lastModified() }
            ?.forEach { ids += it.name.removeSuffix(".jpg.enc") }
    }

    private fun file(id: String) = File(dir, "$id.jpg.enc")

    fun save(id: String, jpeg: ByteArray): Boolean = runCatching {
        file(id).writeBytes(encrypt(jpeg))
        ids.remove(id)
        ids.add(0, id)
    }.isSuccess

    fun jpeg(id: String): ByteArray? = runCatching { decrypt(file(id).readBytes()) }.getOrNull()

    fun bitmap(id: String): ImageBitmap? = if (id !in ids) null else cache.getOrPut(id) {
        jpeg(id)?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
    }

    fun delete(id: String) {
        file(id).delete()
        ids.remove(id)
        cache.remove(id)
    }

    fun clear() {
        dir.deleteRecursively()
        dir.mkdirs()
        ids.clear()
        cache.clear()
    }

    /** Copies one snapshot into the phone's gallery (Pictures/Pendant MCP). Android 10+ needs no permission. */
    fun exportToGallery(ctx: Context, id: String): String {
        if (Build.VERSION.SDK_INT < 29) return "Saving to the gallery needs Android 10 or newer"
        val data = jpeg(id) ?: return "Couldn't read that snapshot"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "pendant_$id.jpg")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Pendant MCP")
        }
        val uri = ctx.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return "Couldn't save to the gallery"
        ctx.contentResolver.openOutputStream(uri)?.use { it.write(data) }
        return "Saved to Gallery › Pictures › Pendant MCP"
    }
}

/** Horizontal strip of saved snapshots at the top of Memory; tap one to view, export or delete it. */
@Composable
fun SnapshotStrip(vm: AppVm) {
    val store = vm.snapshots
    var open by remember { mutableStateOf<String?>(null) }
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { SectionHeader("Snapshots", store.ids.size.takeIf { it > 0 }) }
            // button way to take one; the voice way is saying "take a snapshot" to the pendant or in Ask
            Button(onClick = { vm.takeSnapshot() }, shape = CircleShape, modifier = Modifier.padding(top = 10.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
                Icon(Icons.Default.PhotoCamera, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Take snapshot")
            }
        }
        Text(if (store.ids.isEmpty()) "Tap the button, press SNAPSHOT on the pendant, or say \u201Ctake a snapshot\u201D."
             else "Or say \u201Ctake a snapshot\u201D to your pendant.",
            style = MaterialTheme.typography.bodyMedium, color = pc.muted)
        if (store.ids.isNotEmpty()) Spacer(Modifier.height(8.dp))
        if (store.ids.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(store.ids, key = { it }) { id ->
                val img = store.bitmap(id)
                Box(Modifier.size(96.dp).clip(RoundedCornerShape(16.dp)).background(pc.cardAlt).clickable { open = id }) {
                    img?.let { Image(it, "Snapshot", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                }
            }
        }
    }
    open?.let { id -> SnapshotViewer(vm, id) { open = null } }
}

@Composable
private fun SnapshotViewer(vm: AppVm, id: String, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val img = vm.snapshots.bitmap(id)
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            img?.let { Image(it, "Snapshot", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().align(Alignment.Center)) }
            IconButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)) {
                Icon(Icons.Default.Close, "Close", tint = Color.White)
            }
            Row(
                Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(onClick = { vm.toast.value = vm.snapshots.exportToGallery(ctx, id) }, shape = CircleShape) {
                    Icon(Icons.Default.Download, null); Spacer(Modifier.width(6.dp)); Text("Save to gallery")
                }
                Button(
                    onClick = { vm.snapshots.delete(id); onClose() }, shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.15f), contentColor = Color.White),
                ) { Icon(Icons.Default.Delete, null); Spacer(Modifier.width(6.dp)); Text("Delete") }
            }
        }
    }
}
