package com.example.ayirici

import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest

data class MediaItem(
    val id: Long,
    val uri: Uri,
    val name: String,
    val bucket: String, // "WhatsApp", "Ekran Görüntüleri", "Diğer"
    val sizeBytes: Long,
    val dateAdded: Long,
    var duplicateGroupId: String? = null,
    var isPrimaryInDuplicate: Boolean = false
)

enum class FilterMode { ALL, WHATSAPP, SCREENSHOTS, DUPLICATES, LOW_QUALITY }

class MainActivity : AppCompatActivity() {

    private val allItems = mutableListOf<MediaItem>()
    private val visibleItems = mutableListOf<MediaItem>()
    private val selectedIds = linkedSetOf<Long>()

    private var currentFilter = FilterMode.ALL
    private var lowQualityThresholdBytes: Long = 50L * 1024L

    private lateinit var tvStats: TextView
    private lateinit var tvThreshold: TextView
    private lateinit var tvStatus: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var rvGallery: RecyclerView
    private lateinit var adapter: GalleryAdapter

    private var pendingDeleteIds: List<Long> = emptyList()

    private val deleteSenderLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                removeDeletedFromLists(pendingDeleteIds)
                toast("Seçilen dosyalar silindi.")
            } else {
                toast("Silme işlemi iptal edildi.")
            }
            pendingDeleteIds = emptyList()
        }

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
            val granted = grants.values.any { it }
            if (granted) {
                scanMedia()
            } else {
                toast("Galeri izni verilmedi. 'Tara' ile tekrar deneyin.")
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            buildUi()
            requestMediaPermissionsOnly()
        } catch (e: Throwable) {
            toast("Açılış hatası: ${e.javaClass.simpleName}")
        }
    }

    private fun requestMediaPermissionsOnly() {
        val perms = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(android.Manifest.permission.READ_MEDIA_IMAGES)
        } else {
            arrayOf(android.Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        val alreadyGranted = perms.all {
            checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
        if (alreadyGranted) {
            scanMedia()
        } else {
            permissionLauncher.launch(perms)
        }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(24, 32, 24, 24)
        }

        val title = TextView(this).apply {
            text = "Resim Ayırıcı"
            textSize = 26f
            setTextColor(Color.WHITE)
        }
        root.addView(title)

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 14, 0, 8)
        }
        row1.addView(makeBtn("Tara", "#2563EB") { scanMedia() }, weightParams())
        row1.addView(makeBtn("Çiftleri Bul", "#7C3AED") { detectDuplicatesAndSelectCopies() }, weightParams())
        row1.addView(makeBtn("Temizle", "#334155") {
            selectedIds.clear()
            refreshSelectionUi()
        }, weightParams())
        root.addView(row1)

        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 10)
        }
        row2.addView(makeBtn("Seçilenleri Sil", "#DC2626") {
            deleteSelectedSafely(selectedIds.toList())
        }, weightParams())
        row2.addView(makeBtn("Çift 1 Sil", "#EA580C") {
            val copyIds = allItems
                .filter { it.duplicateGroupId != null && !it.isPrimaryInDuplicate }
                .map { it.id }
            if (copyIds.isEmpty()) {
                toast("Önce 'Çiftleri Bul' ile kopyaları tarayın.")
            } else {
                deleteSelectedSafely(copyIds)
            }
        }, weightParams())
        row2.addView(makeBtn("Klasöre Aktar", "#0D9488") {
            moveSelectedToFolder()
        }, weightParams())
        root.addView(row2)

        tvThreshold = TextView(this).apply {
            text = "Düşük kalite eşiği: 50 KB altı"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13f
        }
        root.addView(tvThreshold)

        val seekBar = SeekBar(this).apply {
            max = 500
            progress = 50
            setPadding(0, 6, 0, 10)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                    val kb = value.coerceAtLeast(1)
                    lowQualityThresholdBytes = kb * 1024L
                    tvThreshold.text = "Düşük kalite eşiği: $kb KB altı"
                }

                override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    if (currentFilter == FilterMode.LOW_QUALITY) {
                        applyFilterInternal()
                    }
                }
            })
        }
        root.addView(seekBar)

        val filters = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, 8)
        }
        filters.addView(makeBtn("Hepsi", "#1E293B") { setFilter(FilterMode.ALL) }, weightParams())
        filters.addView(makeBtn("WhatsApp", "#1E293B") { setFilter(FilterMode.WHATSAPP) }, weightParams())
        filters.addView(makeBtn("Ekran G.", "#1E293B") { setFilter(FilterMode.SCREENSHOTS) }, weightParams())
        filters.addView(makeBtn("Çiftler", "#1E293B") { setFilter(FilterMode.DUPLICATES) }, weightParams())
        filters.addView(makeBtn("Düşük KB", "#1E293B") { setFilter(FilterMode.LOW_QUALITY) }, weightParams())
        root.addView(filters)

        val selectRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 6)
        }
        tvStats = TextView(this).apply {
            text = "Toplam: 0 | Görünen: 0 | Seçili: 0"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 13f
        }
        selectRow.addView(tvStats, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val btnSelectVisible = makeBtn("Görüneni Seç", "#334155") {
            visibleItems.forEach { selectedIds.add(it.id) }
            refreshSelectionUi()
        }
        selectRow.addView(btnSelectVisible)
        root.addView(selectRow)

        tvStatus = TextView(this).apply {
            text = ""
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 12f
            visibility = View.GONE
        }
        root.addView(tvStatus)

        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = false
            max = 100
            progress = 0
            visibility = View.GONE
            setPadding(0, 4, 0, 8)
        }
        root.addView(progressBar)

        adapter = GalleryAdapter(
            items = visibleItems,
            isSelected = { selectedIds.contains(it.id) },
            onToggle = { item ->
                if (!selectedIds.add(item.id)) {
                    selectedIds.remove(item.id)
                }
                refreshSelectionUi(onlyItemId = item.id)
            }
        )

        rvGallery = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 3)
            adapter = this@MainActivity.adapter
            setHasFixedSize(true)
        }
        root.addView(
            rvGallery,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        setContentView(root)
    }

    private fun scanMedia() {
        setBusy(true, "Medya taranıyor...", 0)
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                val list = mutableListOf<MediaItem>()
                val projection = arrayOf(
                    MediaStore.Images.Media._ID,
                    MediaStore.Images.Media.DISPLAY_NAME,
                    MediaStore.Images.Media.BUCKET_DISPLAY_NAME,
                    MediaStore.Images.Media.RELATIVE_PATH,
                    MediaStore.Images.Media.SIZE,
                    MediaStore.Images.Media.DATE_ADDED
                )
                runCatching {
                    contentResolver.query(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        projection,
                        null,
                        null,
                        "${MediaStore.Images.Media.DATE_ADDED} DESC"
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                        val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                        val bucketCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME)
                        val pathCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.RELATIVE_PATH)
                        val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                        val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)

                        while (cursor.moveToNext()) {
                            val id = cursor.getLong(idCol)
                            val name = cursor.getString(nameCol) ?: "IMG_$id"
                            val bucketRaw = (cursor.getString(bucketCol) ?: "") + " " + (cursor.getString(pathCol) ?: "")
                            val bucket = when {
                                bucketRaw.contains("WhatsApp", ignoreCase = true) -> "WhatsApp"
                                bucketRaw.contains("Screenshot", ignoreCase = true) ||
                                    bucketRaw.contains("Ekran", ignoreCase = true) -> "Ekran Görüntüleri"
                                else -> "Diğer"
                            }
                            val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                            list.add(
                                MediaItem(
                                    id = id,
                                    uri = uri,
                                    name = name,
                                    bucket = bucket,
                                    sizeBytes = cursor.getLong(sizeCol),
                                    dateAdded = cursor.getLong(dateCol)
                                )
                            )
                        }
                    }
                }
                list
            }

            allItems.clear()
            allItems.addAll(loaded)
            selectedIds.clear()
            applyFilterInternal()
            setBusy(false, "", 0)
        }
    }

    private fun detectDuplicatesAndSelectCopies() {
        if (allItems.isEmpty()) return
        setBusy(true, "Çift resimler taranıyor...", 0)

        lifecycleScope.launch {
            val resultIds = withContext(Dispatchers.IO) {
                allItems.forEach {
                    it.duplicateGroupId = null
                    it.isPrimaryInDuplicate = false
                }

                val candidates = allItems
                    .filter { it.sizeBytes > 0L }
                    .groupBy { it.sizeBytes }
                    .values
                    .filter { it.size > 1 }
                    .flatten()

                val total = candidates.size.coerceAtLeast(1)
                val byHash = linkedMapOf<String, MutableList<MediaItem>>()

                candidates.forEachIndexed { index, item ->
                    if (index % 50 == 0) {
                        val pct = ((index * 100) / total).coerceIn(0, 99)
                        withContext(Dispatchers.Main) {
                            progressBar.progress = pct
                            tvStatus.text = "Çiftler kontrol ediliyor: $index / $total"
                        }
                    }
                    val hash = sha256OfUri(item.uri)
                    if (hash != null) {
                        byHash.getOrPut(hash) { mutableListOf() }.add(item)
                    }
                }

                val autoSelected = mutableListOf<Long>()
                var groupCounter = 1
                byHash.values.filter { it.size > 1 }.forEach { group ->
                    val gid = "DUP-${groupCounter++}"
                    val sorted = group.sortedBy { it.dateAdded }
                    sorted.forEachIndexed { idx, item ->
                        item.duplicateGroupId = gid
                        if (idx == 0) {
                            item.isPrimaryInDuplicate = true
                        } else {
                            item.isPrimaryInDuplicate = false
                            autoSelected.add(item.id)
                        }
                    }
                }
                autoSelected
            }

            selectedIds.clear()
            selectedIds.addAll(resultIds)
            currentFilter = FilterMode.DUPLICATES
            applyFilterInternal()
            setBusy(false, "", 0)
            toast("${resultIds.size} kopya seçildi. Ana kopyalar korundu.")
        }
    }

    private fun sha256OfUri(uri: Uri): String? {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            contentResolver.openInputStream(uri)?.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    digest.update(buf, 0, read)
                }
            } ?: return null
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun moveSelectedToFolder() {
        val ids = selectedIds.toList()
        if (ids.isEmpty()) {
            toast("Aktarılacak resim seçili değil.")
            return
        }

        setBusy(true, "Klasöre aktarılıyor...", 0)
        lifecycleScope.launch {
            val movedCount = withContext(Dispatchers.IO) {
                var ok = 0
                val total = ids.size.coerceAtLeast(1)
                ids.forEachIndexed { index, id ->
                    val item = allItems.firstOrNull { it.id == id } ?: return@forEachIndexed
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, item.name)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            put(
                                MediaStore.Images.Media.RELATIVE_PATH,
                                "${Environment.DIRECTORY_PICTURES}/AyiriciAktarilan"
                            )
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                        }
                    }
                    val targetUri = contentResolver.insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        values
                    )
                    if (targetUri != null) {
                        val copied = try {
                            contentResolver.openInputStream(item.uri)?.use { input ->
                                contentResolver.openOutputStream(targetUri)?.use { output ->
                                    input.copyTo(output)
                                    true
                                } ?: false
                            } ?: false
                        } catch (_: Exception) {
                            false
                        }
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val done = ContentValues().apply {
                                put(MediaStore.Images.Media.IS_PENDING, 0)
                            }
                            contentResolver.update(targetUri, done, null, null)
                        }
                        if (copied) ok++
                    }
                    if (index % 20 == 0) {
                        val pct = ((index * 100) / total).coerceIn(0, 99)
                        withContext(Dispatchers.Main) {
                            progressBar.progress = pct
                            tvStatus.text = "Aktarılıyor: $index / $total"
                        }
                    }
                }
                ok
            }
            setBusy(false, "", 0)
            toast("$movedCount dosya Pictures/AyiriciAktarilan klasörüne kopyalandı.")
        }
    }

    private fun deleteSelectedSafely(ids: List<Long>) {
        if (ids.isEmpty()) {
            toast("Silinecek resim seçili değil.")
            return
        }

        val chunk = ids.take(250)
        val uris = chunk.map { id ->
            ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
        }

        AlertDialog.Builder(this)
            .setTitle("Silme Onayı")
            .setMessage("${chunk.size} dosya silinecek (toplam seçili: ${ids.size}). Devam edilsin mi?")
            .setPositiveButton("Sil") { _, _ ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    pendingDeleteIds = chunk
                    val intentSender = MediaStore.createDeleteRequest(contentResolver, uris).intentSender
                    deleteSenderLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                } else {
                    lifecycleScope.launch {
                        setBusy(true, "Dosyalar siliniyor...", 0)
                        val deleted = withContext(Dispatchers.IO) {
                            val ok = mutableListOf<Long>()
                            chunk.forEach { id ->
                                val u = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                                if (contentResolver.delete(u, null, null) > 0) ok.add(id)
                            }
                            ok
                        }
                        removeDeletedFromLists(deleted)
                        setBusy(false, "", 0)
                        toast("${deleted.size} dosya silindi.")
                    }
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun removeDeletedFromLists(ids: List<Long>) {
        if (ids.isEmpty()) return
        val idSet = ids.toSet()
        allItems.removeAll { it.id in idSet }
        selectedIds.removeAll(idSet)
        applyFilterInternal()
    }

    private fun setFilter(mode: FilterMode) {
        currentFilter = mode
        applyFilterInternal()
    }

    private fun applyFilterInternal() {
        visibleItems.clear()
        val filtered = when (currentFilter) {
            FilterMode.ALL -> allItems
            FilterMode.WHATSAPP -> allItems.filter { it.bucket == "WhatsApp" }
            FilterMode.SCREENSHOTS -> allItems.filter { it.bucket == "Ekran Görüntüleri" }
            FilterMode.DUPLICATES -> allItems.filter { it.duplicateGroupId != null }
            FilterMode.LOW_QUALITY -> allItems.filter { it.sizeBytes in 1..lowQualityThresholdBytes }
        }
        visibleItems.addAll(filtered)
        adapter.notifyDataSetChanged()
        updateStats()
    }

    private fun refreshSelectionUi(onlyItemId: Long? = null) {
        if (onlyItemId != null) {
            val idx = visibleItems.indexOfFirst { it.id == onlyItemId }
            if (idx >= 0) adapter.notifyItemChanged(idx)
        } else {
            adapter.notifyDataSetChanged()
        }
        updateStats()
    }

    private fun updateStats() {
        tvStats.text = "Toplam: ${allItems.size} | Görünen: ${visibleItems.size} | Seçili: ${selectedIds.size}"
    }

    private fun setBusy(busy: Boolean, text: String, progress: Int) {
        progressBar.visibility = if (busy) View.VISIBLE else View.GONE
        progressBar.progress = progress
        tvStatus.visibility = if (busy) View.VISIBLE else View.GONE
        tvStatus.text = text
    }

    private fun makeBtn(label: String, hexColor: String, onClick: () -> Unit): Button {
        return Button(this).apply {
            text = label
            textSize = 11f
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor(hexColor))
                cornerRadius = 24f
            }
            setOnClickListener { onClick() }
        }
    }

    private fun weightParams() = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
        setMargins(4, 0, 4, 0)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}

private class GalleryAdapter(
    private val items: List<MediaItem>,
    private val isSelected: (MediaItem) -> Boolean,
    private val onToggle: (MediaItem) -> Unit
) : RecyclerView.Adapter<GalleryAdapter.VH>() {

    class VH(
        val container: FrameLayout,
        val image: ImageView,
        val badge: TextView,
        val check: CheckBox
    ) : RecyclerView.ViewHolder(container)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val frame = FrameLayout(ctx).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 340)
            setPadding(6, 6, 6, 6)
        }
        val iv = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#1E293B"))
        }
        val badge = TextView(ctx).apply {
            textSize = 10f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CC7C3AED"))
            setPadding(8, 2, 8, 2)
            visibility = View.GONE
        }
        val cb = CheckBox(ctx).apply {
            isClickable = false
            setBackgroundColor(Color.parseColor("#88000000"))
        }
        frame.addView(iv, FrameLayout.LayoutParams(-1, -1))
        frame.addView(badge, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START))
        frame.addView(cb, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END))
        return VH(frame, iv, badge, cb)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        val selected = isSelected(item)

        holder.check.isChecked = selected
        holder.container.foreground = if (selected) {
            GradientDrawable().apply {
                setStroke(8, Color.parseColor("#22C55E"))
            }
        } else null

        if (item.duplicateGroupId != null) {
            holder.badge.visibility = View.VISIBLE
            holder.badge.text = if (item.isPrimaryInDuplicate) "ANA" else "ÇİFT"
        } else {
            holder.badge.visibility = View.GONE
        }

        holder.image.setImageBitmap(decodeThumbnail(holder.image.context, item.uri))
        holder.container.setOnClickListener { onToggle(item) }
    }

    override fun getItemCount(): Int = items.size

    private fun decodeThumbnail(context: android.content.Context, uri: Uri): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }
}
