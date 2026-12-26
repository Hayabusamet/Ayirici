package com.example.ayirici

import android.Manifest
import android.app.Activity
import android.content.ContentUris
import android.content.ContentValues
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var durum: TextView
    private val izinKodu = 101

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val kutu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 96, 48, 48)
        }
        durum = TextView(this).apply { text = "Hazir" }
        val dugme = Button(this).apply {
            text = "Resimleri ayir"
            setOnClickListener {
                val izin = if (Build.VERSION.SDK_INT >= 33)
                    Manifest.permission.READ_MEDIA_IMAGES
                else
                    Manifest.permission.READ_EXTERNAL_STORAGE
                if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(izin) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(izin), izinKodu)
                } else {
                    ayir()
                }
            }
        }
        kutu.addView(dugme)
        kutu.addView(durum)
        setContentView(kutu)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == izinKodu && grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            ayir()
        } else {
            durum.text = "Izin verilmedi"
        }
    }

    private fun kategori(yol: String, genislik: Int, yukseklik: Int, boyut: Long): String {
        val y = yol.lowercase()
        return when {
            y.contains("/ayrilmis/") -> "ATLA"
            boyut < 50_000 || (genislik in 1..639 && yukseklik in 1..639) -> "Dusuk kalite"
            y.contains("whatsapp") -> "WhatsApp"
            y.contains("screenshot") || y.contains("ekran") -> "Ekran goruntuleri"
            y.contains("dcim/camera") || y.contains("dcim/") -> "Kamera"
            y.contains("instagram") || y.contains("telegram") ||
                y.contains("facebook") || y.contains("twitter") ||
                y.contains("tiktok") || y.contains("snapchat") ||
                y.contains("download") -> "Sosyal medya"
            else -> "Diger"
        }
    }

    private fun ayir() {
        durum.text = "Calisiyor..."
        thread {
            var sayi = 0
            val kolonlar = arrayOf(
                MediaStore.Images.Media._ID,
                MediaStore.Images.Media.DISPLAY_NAME,
                MediaStore.Images.Media.MIME_TYPE,
                MediaStore.Images.Media.WIDTH,
                MediaStore.Images.Media.HEIGHT,
                MediaStore.Images.Media.SIZE,
                MediaStore.Images.Media.DATA
            )
            val sorgu = contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                kolonlar, null, null, null
            )
            sorgu?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val ad = c.getString(1) ?: continue
                    val tur = c.getString(2) ?: "image/jpeg"
                    val g = c.getInt(3)
                    val h = c.getInt(4)
                    val boyut = c.getLong(5)
                    val yol = c.getString(6) ?: ""
                    val kat = kategori(yol, g, h, boyut)
                    if (kat == "ATLA") continue

                    val kaynak = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id
                    )
                    val degerler = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, ad)
                        put(MediaStore.Images.Media.MIME_TYPE, tur)
                        if (Build.VERSION.SDK_INT >= 29) {
                            put(
                                MediaStore.Images.Media.RELATIVE_PATH,
                                "Pictures/Ayrilmis/$kat"
                            )
                        }
                    }
                    val hedef = contentResolver.insert(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, degerler
                    ) ?: continue
                    try {
                        contentResolver.openInputStream(kaynak)?.use { gir ->
                            contentResolver.openOutputStream(hedef)?.use { cik ->
                                gir.copyTo(cik)
                            }
                        }
                        sayi++
                        if (sayi % 20 == 0) {
                            runOnUiThread { durum.text = "$sayi resim kopyalandi" }
                        }
                    } catch (e: Exception) {
                        contentResolver.delete(hedef, null, null)
                    }
                }
            }
            runOnUiThread { durum.text = "Bitti. $sayi resim kopyalandi." }
        }
    }
}
