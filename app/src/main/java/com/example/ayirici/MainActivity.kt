package com.example.ayirici

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Size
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val ana = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 48, 24, 24)
        }

        val ustSatir = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val taraBtn = Button(this).apply {
            text = "Tara"
            setOnClickListener { izinKontrolVeTara() }
        }
        val tumunuSecBtn = Button(this).apply {
            text = "Gruptakileri Seç"
            setOnClickListener { gruptakileriSec() }
        }
        val temizleSecimBtn = Button(this).apply {
            text = "Seçimi Kaldır"
            setOnClickListener {
                seciliIdler.clear()
                listeyiCiz()
            }
        }
        ustSatir.addView(taraBtn)
        ustSatir.addView(tumunuSecBtn)
        ustSatir.addView(temizleSecimBtn)
        ana.addView(ustSatir)

        val islemSatir = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val silBtn = Button(this).apply {
            text = "Seçilenleri Sil"
            setOnClickListener { secilenleriSil() }
        }
        val aktarBtn = Button(this).apply {
            text = "Aktar"
            setOnClickListener { aktarDialogAc() }
        }
        islemSatir.addView(silBtn)
        islemSatir.addView(aktarBtn)
        ana.addView(islemSatir)

        kaliteYazi = TextView(this).apply {
            text = "Düşük kalite eşiği: ${minBoyutKb} KB altı"
            setPadding(0, 12, 0, 4)
        }
        kaliteBar = SeekBar(this).apply {
            max = 500
            progress = minBoyutKb
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    minBoyutKb = progress.coerceAtLeast(10)
                    kaliteYazi.text = "Düşük kalite eşiği: ${minBoyutKb} KB altı"
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    yenidenSiniflandirVeCiz()
                }
            })
        }
        ana.addView(kaliteYazi)
        ana.addView(kaliteBar)

        val sekmeKaydir = HorizontalScrollView(this)
        val sekmeKutu = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (kat in kategoriler) {
            val btn = Button(this).apply {
                text = kat
                setOnClickListener {
                    aktifKategori = kat
                    listeyiCiz()
                }
            }
            sekmeKutu.addView(btn)
        }
        sekmeKaydir.addView(sekmeKutu)
        ana.addView(sekmeKaydir)

        durumYazi = TextView(this).apply {
            text = "Başlamak için Tara butonuna bas."
            setPadding(0, 12, 0, 12)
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

    private fun listeyiCiz() {
        kategoriKutu.removeAllViews()
        val gruplar = gorunenGruplar()
        durumYazi.text = "Toplam: ${tumResimler.size} | Görünen: ${gruplar.values.sumOf { it.size }} | Seçili: ${seciliIdler.size}"

        for ((baslik, ogeler) in gruplar) {
            val baslikSatir = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 24, 0, 8)
            }
            val baslikTv = TextView(this).apply {
                text = "$baslik (${ogeler.size})"
                textSize = 18f
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val grubuSecBtn = Button(this).apply {
                text = "Tümünü Seç"
                setOnClickListener {
                    ogeler.forEach { seciliIdler.add(it.id) }
                    listeyiCiz()
                }
            }
            baslikSatir.addView(baslikTv)
            baslikSatir.addView(grubuSecBtn)
            kategoriKutu.addView(baslikSatir)

            val yatayScroll = HorizontalScrollView(this)
            val satir = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

            for (oge in ogeler.take(80)) {
                val kart = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(8, 8, 16, 8)
                }
                val cb = CheckBox(this).apply {
                    text = oge.ad.take(12)
                    isChecked = seciliIdler.contains(oge.id)
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) seciliIdler.add(oge.id) else seciliIdler.remove(oge.id)
                        durumYazi.text = "Toplam: ${tumResimler.size} | Görünen: ${gruplar.values.sumOf { it.size }} | Seçili: ${seciliIdler.size}"
                    }
                }
                val img = ImageView(this).apply {
                    layoutParams = LinearLayout.LayoutParams(240, 240)
                    scaleType = ImageView.ScaleType.CENTER_CROP
                }
                val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, oge.id)
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        img.setImageBitmap(contentResolver.loadThumbnail(uri, Size(240, 240), null))
                    } else {
                        contentResolver.openInputStream(uri)?.use {
                            img.setImageBitmap(BitmapFactory.decodeStream(it))
                        }
                    }
                } catch (_: Exception) {
                    img.visibility = View.GONE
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
