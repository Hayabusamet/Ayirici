package com.example.ayirici

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

data class ResimOge(
    val id: Long,
    val ad: String,
    val tur: String,
    val yol: String,
    val boyut: Long,
    val genislik: Int,
    val yukseklik: Int,
    val kategori: String
)

class MainActivity : Activity() {
    private val izinKodu = 101
    private val silmeIstekKodu = 201

    private lateinit var durumYazi: TextView
    private lateinit var kategoriKutu: LinearLayout
    private lateinit var kaliteBar: SeekBar
    private lateinit var kaliteYazi: TextView
    private var sesUreteci: ToneGenerator? = null

    private val tumResimler = mutableListOf<ResimOge>()
    private val seciliIdler = mutableSetOf<Long>()
    private var bekleyenSilmeIdler: List<Long> = emptyList()
    private var minBoyutKb = 50

    private val kategoriler = listOf(
        "Hepsi",
        "WhatsApp",
        "Ekran Görüntüleri",
        "Kamera",
        "Instagram",
        "Facebook",
        "Bluetooth",
        "Düşük Kalite"
    )
    private var aktifKategori = "Hepsi"

    private fun dinkSes(tip: Int = ToneGenerator.TONE_PROP_BEEP) {
        try {
            if (sesUreteci == null) {
                sesUreteci = ToneGenerator(AudioManager.STREAM_MUSIC, 65)
            }
            sesUreteci?.startTone(tip, 65)
        } catch (_: Exception) {
        }
    }

    private fun yuvarlakArkaPlan(
        renkHex: String,
        radiusDp: Float = 24f,
        kenarHex: String? = null
    ): GradientDrawable {
        val scale = resources.displayMetrics.density
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * scale
            setColor(Color.parseColor(renkHex))
            if (kenarHex != null) {
                setStroke((1f * scale).toInt().coerceAtLeast(1), Color.parseColor(kenarHex))
            }
        }
    }

    private fun stilButon(
        metin: String,
        dolguHex: String,
        yaziHex: String = "#FFFFFF",
        onClick: () -> Unit
    ): Button {
        return Button(this).apply {
            text = metin
            setTextColor(Color.parseColor(yaziHex))
            textSize = 13f
            isAllCaps = false
            background = yuvarlakArkaPlan(dolguHex, 20f)
            val padX = (14 * resources.displayMetrics.density).toInt()
            val padY = (10 * resources.displayMetrics.density).toInt()
            setPadding(padX, padY, padX, padY)
            setOnClickListener {
                dinkSes()
                onClick()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val ana = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(24, 56, 24, 24)
        }

        val baslikTv = TextView(this).apply {
            text = "Resim Ayirici"
            textSize = 24f
            setTextColor(Color.parseColor("#F8FAFC"))
            setPadding(4, 0, 0, 12)
        }
        ana.addView(baslikTv)

        val ustSatir = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val taraBtn = stilButon("↻ Tara", "#2563EB") { izinKontrolVeTara() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 8
            }
        }
        val secBtn = stilButon("☑ Grubu Seç", "#1E293B") { gruptakileriSec() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 8
            }
        }
        val temizleBtn = stilButon("✕ Temizle", "#1E293B") {
            seciliIdler.clear()
            listeyiCiz()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        ustSatir.addView(taraBtn)
        ustSatir.addView(secBtn)
        ustSatir.addView(temizleBtn)
        ana.addView(ustSatir)

        val islemSatir = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 12)
        }
        val silBtn = stilButon("🗑 Seçilenleri Sil", "#DC2626") { secilenleriSil() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                rightMargin = 10
            }
        }
        val aktarBtn = stilButon("📁 Klasöre Aktar", "#0D9488") { aktarDialogAc() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        islemSatir.addView(silBtn)
        islemSatir.addView(aktarBtn)
        ana.addView(islemSatir)

        val filtreKart = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = yuvarlakArkaPlan("#1E293B", 18f, "#334155")
            setPadding(20, 14, 20, 14)
        }
        kaliteYazi = TextView(this).apply {
            text = "Düşük kalite eşiği: ${minBoyutKb} KB altı"
            setTextColor(Color.parseColor("#E2E8F0"))
            textSize = 13f
        }
        kaliteBar = SeekBar(this).apply {
            max = 500
            progress = minBoyutKb
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    minBoyutKb = progress.coerceAtLeast(10)
                    kaliteYazi.text = "Düşük kalite eşiği: ${minBoyutKb} KB altı"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {
                    dinkSes(ToneGenerator.TONE_PROP_PROMPT)
                }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    yenidenSiniflandirVeCiz()
                }
            })
        }
        filtreKart.addView(kaliteYazi)
        filtreKart.addView(kaliteBar)
        ana.addView(filtreKart)

        val sekmeKaydir = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            setPadding(0, 14, 0, 8)
        }
        val sekmeKutu = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (kat in kategoriler) {
            val aktif = kat == aktifKategori
            val btn = stilButon(
                kat,
                if (aktif) "#38BDF8" else "#1E293B",
                if (aktif) "#0F172A" else "#CBD5E1"
            ) {
                aktifKategori = kat
                listeyiCiz()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = 10 }
            }
            sekmeKutu.addView(btn)
        }
        sekmeKaydir.addView(sekmeKutu)
        ana.addView(sekmeKaydir)

        durumYazi = TextView(this).apply {
            text = "Resimler taranıyor..."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            setPadding(4, 6, 4, 10)
        }
        ana.addView(durumYazi)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        kategoriKutu = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(kategoriKutu)
        ana.addView(scroll)

        setContentView(ana)
        izinKontrolVeTara()
    }

    override fun onDestroy() {
        sesUreteci?.release()
        sesUreteci = null
        super.onDestroy()
    }

    private fun izinKontrolVeTara() {
        val izin = if (Build.VERSION.SDK_INT >= 33)
            Manifest.permission.READ_MEDIA_IMAGES
        else
            Manifest.permission.READ_EXTERNAL_STORAGE

        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(izin) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(izin), izinKodu)
        } else {
            resimleriTara()
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == izinKodu && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            resimleriTara()
        } else {
            durumYazi.text = "Galeri izni verilmedi."
        }
    }

    private fun kategoriBelirle(yol: String, boyut: Long, g: Int, h: Int): String {
        val y = yol.lowercase()
        val esikBayt = minBoyutKb * 1024L
        return when {
            boyut in 1 until esikBayt || (g in 1..479 && h in 1..479) -> "Düşük Kalite"
            y.contains("whatsapp") -> "WhatsApp"
            y.contains("screenshot") || y.contains("ekran") -> "Ekran Görüntüleri"
            y.contains("instagram") -> "Instagram"
            y.contains("facebook") || y.contains("fb_") -> "Facebook"
            y.contains("bluetooth") -> "Bluetooth"
            y.contains("dcim/camera") || y.contains("camera") -> "Kamera"
            else -> "Kamera"
        }
    }

    private fun resimleriTara() {
        durumYazi.text = "Resimler taranıyor..."
        thread {
            val liste = mutableListOf<ResimOge>()
            val kolonlar = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.DATA,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT
            )
            contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                kolonlar,
                null,
                null,
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val adIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val turIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                val yolIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.DATA)
                val boyIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val gIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.WIDTH)
                val hIdx = c.getColumnIndexOrThrow(MediaStore.Images.Media.HEIGHT)

                while (c.moveToNext()) {
                    val id = c.getLong(idIdx)
                    val ad = c.getString(adIdx) ?: "resim"
                    val tur = c.getString(turIdx) ?: "image/jpeg"
                    val yol = c.getString(yolIdx) ?: ""
                    val boyut = c.getLong(boyIdx)
                    val g = c.getInt(gIdx)
                    val h = c.getInt(hIdx)
                    val kat = kategoriBelirle(yol, boyut, g, h)
                    liste.add(ResimOge(id, ad, tur, yol, boyut, g, h, kat))
                }
            }

            runOnUiThread {
                tumResimler.clear()
                tumResimler.addAll(liste)
                listeyiCiz()
            }
        }
    }

    private fun yenidenSiniflandirVeCiz() {
        val guncel = tumResimler.map {
            it.copy(kategori = kategoriBelirle(it.yol, it.boyut, it.genislik, it.yukseklik))
        }
        tumResimler.clear()
        tumResimler.addAll(guncel)
        listeyiCiz()
    }

    private fun gorunenGruplar(): Map<String, List<ResimOge>> {
        val filtreli = if (aktifKategori == "Hepsi") {
            tumResimler
        } else {
            tumResimler.filter { it.kategori == aktifKategori }
        }
        return filtreli.groupBy { it.kategori }
    }

    private fun gruptakileriSec() {
        val gruplar = gorunenGruplar()
        gruplar.values.flatten().forEach { seciliIdler.add(it.id) }
        listeyiCiz()
    }

    private fun onizlemeAc(oge: ResimOge) {
        dinkSes()
        val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, oge.id)
        val kutu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0F172A"))
            setPadding(24, 24, 24, 24)
        }
        val buyukImg = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (340 * resources.displayMetrics.density).toInt()
            )
            scaleType = ImageView.ScaleType.FIT_CENTER
            try {
                contentResolver.openInputStream(uri)?.use { setImageBitmap(BitmapFactory.decodeStream(it)) }
            } catch (_: Exception) {
            }
        }
        val kb = oge.boyut / 1024
        val bilgiTv = TextView(this).apply {
            text = "${oge.ad}\n${oge.kategori} • ${kb} KB • ${oge.genislik}x${oge.yukseklik}\n${oge.yol}"
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 12f
            setPadding(0, 16, 0, 0)
        }
        kutu.addView(buyukImg)
        kutu.addView(bilgiTv)

        AlertDialog.Builder(this)
            .setTitle("Önizleme")
            .setView(kutu)
            .setPositiveButton("Sil") { _, _ ->
                dinkSes(ToneGenerator.TONE_PROP_NACK)
                seciliIdler.clear()
                seciliIdler.add(oge.id)
                secilenleriSil()
            }
            .setNeutralButton("Aktar") { _, _ ->
                dinkSes()
                seciliIdler.clear()
                seciliIdler.add(oge.id)
                aktarDialogAc()
            }
            .setNegativeButton("Kapat", null)
            .show()
    }

    private fun listeyiCiz() {
        kategoriKutu.removeAllViews()
        val gruplar = gorunenGruplar()
        durumYazi.text = "Toplam: ${tumResimler.size} | Görünen: ${gruplar.values.sumOf { it.size }} | Seçili: ${seciliIdler.size}"

        for ((baslik, ogeler) in gruplar) {
            val baslikSatir = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 22, 0, 8)
            }
            val baslikTv = TextView(this).apply {
                text = "📂 $baslik (${ogeler.size})"
                textSize = 17f
                setTextColor(Color.parseColor("#F8FAFC"))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val grubuSecBtn = stilButon("Tümünü Seç", "#334155") {
                ogeler.forEach { seciliIdler.add(it.id) }
                listeyiCiz()
            }
            baslikSatir.addView(baslikTv)
            baslikSatir.addView(grubuSecBtn)
            kategoriKutu.addView(baslikSatir)

            val yatayScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
            val satir = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

            for (oge in ogeler.take(80)) {
                val secili = seciliIdler.contains(oge.id)
                val kart = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = yuvarlakArkaPlan(
                        if (secili) "#172554" else "#1E293B",
                        16f,
                        if (secili) "#38BDF8" else "#334155"
                    )
                    setPadding(12, 12, 12, 10)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = 14 }
                }
                val img = ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(250, 250)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setOnClickListener { onizlemeAc(oge) }
                }
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, oge.id)
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        img.setImageBitmap(contentResolver.loadThumbnail(uri, Size(250, 250), null))
                    } else {
                        contentResolver.openInputStream(uri)?.use {
                            img.setImageBitmap(BitmapFactory.decodeStream(it))
                        }
                    }
                } catch (_: Exception) {
                    img.visibility = View.GONE
                }
                val cb = CheckBox(this).apply {
                    text = oge.ad.take(12)
                    setTextColor(Color.parseColor("#E2E8F0"))
                    isChecked = secili
                    setOnCheckedChangeListener { _, checked ->
                        dinkSes(ToneGenerator.TONE_PROP_PROMPT)
                        if (checked) seciliIdler.add(oge.id) else seciliIdler.remove(oge.id)
                        durumYazi.text = "Toplam: ${tumResimler.size} | Görünen: ${gruplar.values.sumOf { it.size }} | Seçili: ${seciliIdler.size}"
                    }
                }
                kart.addView(img)
                kart.addView(cb)
                satir.addView(kart)
            }
            yatayScroll.addView(satir)
            kategoriKutu.addView(yatayScroll)
        }
    }

    private fun secilenleriSil() {
        if (seciliIdler.isEmpty()) {
            Toast.makeText(this, "Önce resim seç.", Toast.LENGTH_SHORT).show()
            return
        }
        val idler = seciliIdler.toList()
        val uriler = idler.map { ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, it) }

        if (Build.VERSION.SDK_INT >= 30) {
            val pi = MediaStore.createDeleteRequest(contentResolver, uriler)
            bekleyenSilmeIdler = idler
            startIntentSenderForResult(pi.intentSender, silmeIstekKodu, null, 0, 0, 0)
        } else {
            thread {
                uriler.forEach { contentResolver.delete(it, null, null) }
                runOnUiThread {
                    seciliIdler.removeAll(idler.toSet())
                    resimleriTara()
                }
            }
        }
    }

    private fun aktarDialogAc() {
        if (seciliIdler.isEmpty()) {
            Toast.makeText(this, "Önce resim seç.", Toast.LENGTH_SHORT).show()
            return
        }
        val hedefler = listOf(
            "Pictures/Temizlenen/WhatsApp",
            "Pictures/Temizlenen/EkranGoruntuleri",
            "Pictures/Temizlenen/Kamera",
            "Pictures/Temizlenen/SosyalMedya",
            "Pictures/Temizlenen/Arsiv"
        )
        val spinner = Spinner(this).apply {
            adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, hedefler)
        }
        AlertDialog.Builder(this)
            .setTitle("Seçilenleri Aktar")
            .setView(spinner)
            .setPositiveButton("Aktar") { _, _ ->
                val hedefKlasor = hedefler[spinner.selectedItemPosition]
                secilenleriAktar(hedefKlasor)
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun secilenleriAktar(hedefKlasor: String) {
        val idler = seciliIdler.toList()
        thread {
            var aktarilan = 0
            for (id in idler) {
                val oge = tumResimler.find { it.id == id } ?: continue
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        val cv = ContentValues().apply {
                            put(MediaStore.Images.Media.IS_PENDING, 1)
                            put(MediaStore.Images.Media.RELATIVE_PATH, hedefKlasor)
                        }
                        contentResolver.update(uri, cv, null, null)
                        cv.clear()
                        cv.put(MediaStore.Images.Media.IS_PENDING, 0)
                        contentResolver.update(uri, cv, null, null)
                        aktarilan++
                    }
                } catch (_: RecoverableSecurityException) {
                } catch (_: Exception) {
                }
            }
            runOnUiThread {
                Toast.makeText(this, "$aktarilan resim aktarıldı.", Toast.LENGTH_SHORT).show()
                seciliIdler.removeAll(idler.toSet())
                resimleriTara()
            }
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: android.content.Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == silmeIstekKodu) {
            if (resultCode == RESULT_OK) {
                seciliIdler.removeAll(bekleyenSilmeIdler.toSet())
                bekleyenSilmeIdler = emptyList()
                resimleriTara()
            } else {
                Toast.makeText(this, "Silme iptal edildi.", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
