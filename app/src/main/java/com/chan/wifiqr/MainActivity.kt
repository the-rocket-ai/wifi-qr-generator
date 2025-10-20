package com.chan.wifiqr

import android.Manifest
import android.content.ContentValues
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.core.content.FileProvider
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.MultiFormatWriter
import com.google.zxing.common.BitMatrix

class MainActivity : AppCompatActivity() {

    private lateinit var inputSsid: EditText
    private lateinit var inputPassword: EditText
    private lateinit var checkboxShowPassword: CheckBox
    private lateinit var spinnerSecurity: Spinner
    private lateinit var checkboxHidden: CheckBox
    private lateinit var imageQr: ImageView
    private lateinit var buttonAutoFill: Button
    private lateinit var buttonGenerate: Button
    private lateinit var buttonSavedNetworks: Button
    private lateinit var buttonShare: Button

    private var qrBitmap: Bitmap? = null

    private val requestPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { _ ->
            fillCurrentWifiIfPossible()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        inputSsid = findViewById(R.id.inputSsid)
        inputPassword = findViewById(R.id.inputPassword)
        checkboxShowPassword = findViewById(R.id.checkboxShowPassword)
        spinnerSecurity = findViewById(R.id.spinnerSecurity)
        checkboxHidden = findViewById(R.id.checkboxHidden)
        imageQr = findViewById(R.id.imageQr)
        buttonAutoFill = findViewById(R.id.buttonAutoFill)
        buttonGenerate = findViewById(R.id.buttonGenerate)
        buttonSavedNetworks = findViewById(R.id.buttonSavedNetworks)
        buttonShare = findViewById(R.id.buttonShare)

        setupSecuritySpinner()

        buttonAutoFill.setOnClickListener { ensurePermissionsAndAutoFill() }
        buttonGenerate.setOnClickListener { generateQr() }
        buttonShare.setOnClickListener { shareQr() }
        buttonSavedNetworks.setOnClickListener { showSavedNetworksDialog() }
        checkboxShowPassword.setOnCheckedChangeListener { _, isChecked -> togglePasswordVisibility(isChecked) }
    }

    private fun togglePasswordVisibility(show: Boolean) {
        val pos = inputPassword.selectionStart
        if (show) {
            inputPassword.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
        } else {
            inputPassword.inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        inputPassword.setSelection(pos.coerceAtLeast(0))
    }

    private fun showSavedNetworksDialog() {
        // Try root-based read first (works on all versions if rooted)
        val rootEntries = readWifiEntriesRoot()
        if (rootEntries.isNotEmpty()) {
            val labels = rootEntries.map { sanitizeText(it.ssid) }
            val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, labels)
            val dialog = android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.saved_networks))
                .setAdapter(adapter) { d, which ->
                    val entry = rootEntries[which]
                    inputSsid.setText(sanitizeText(entry.ssid))
                    when (entry.security) {
                        "WEP" -> spinnerSecurity.setSelection(2)
                        "WPA" -> spinnerSecurity.setSelection(1)
                        else -> spinnerSecurity.setSelection(0)
                    }
                    if (!entry.password.isNullOrEmpty()) inputPassword.setText(sanitizeText(entry.password))
                    generateQr()
                    d.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            dialog.show()
            return
        }

        // Fallback: Pre-Android 10 public API (no passwords on most devices)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            toast("Ağ listesi için root gerekli (Android 10+)")
            return
        }
        try {
            val wifiManager = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            val configured = wifiManager?.configuredNetworks
            val ssids = configured?.mapNotNull { it.SSID?.let { s -> sanitizeText(s) } }?.filter { it.isNotBlank() }?.distinct()
            if (ssids.isNullOrEmpty()) {
                toast("Kayıtlı ağ bulunamadı")
                return
            }
            val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, ssids)
            val dialog = android.app.AlertDialog.Builder(this)
                .setTitle(getString(R.string.saved_networks))
                .setAdapter(adapter) { d, which ->
                    val chosenSsid = ssids[which]
                    inputSsid.setText(chosenSsid)
                    autoFillFromConfiguredNetworkPreQ(chosenSsid)
                    generateQr()
                    d.dismiss()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .create()
            dialog.show()
        } catch (e: Exception) {
            toast("Ağ listesi alınamadı: ${e.message}")
        }
    }

    private data class WifiEntry(val ssid: String, val security: String, val password: String?)

    private fun readWifiEntriesRoot(): List<WifiEntry> {
        val results = mutableMapOf<String, WifiEntry>()
        try {
            // Modern store (Android 8+ typically)
            val xml = runSuCat("/data/misc/wifi/WifiConfigStore.xml")
            if (!xml.isNullOrBlank()) parseWifiConfigStoreXml(xml, results)
            // Legacy supplicant
            val conf = runSuCat("/data/misc/wifi/wpa_supplicant.conf")
            if (!conf.isNullOrBlank()) parseWpaSupplicant(conf, results)
        } catch (_: Exception) {
        }
        return results.values.filter { it.ssid.isNotBlank() }.sortedBy { it.ssid }
    }

    private fun runSuCat(path: String): String? {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", "cat $path"))
            val out = proc.inputStream.bufferedReader().use { it.readText() }
            proc.waitFor()
            if (proc.exitValue() == 0) out else null
        } catch (e: Exception) {
            null
        }
    }

    private fun parseWifiConfigStoreXml(xml: String, sink: MutableMap<String, WifiEntry>) {
        // Heuristic parsing; formats vary by OEM/Android version
        val networkBlocks = Regex("<Network.*?>[\\s\\S]*?</Network>").findAll(xml)
        for (m in networkBlocks) {
            val block = m.value
            val ssid = Regex("<string name=\"SSID\">(.*?)</string>").find(block)?.groupValues?.getOrNull(1)?.trim('"')
            val psk = Regex("<string name=\"PreSharedKey\">(.*?)</string>").find(block)?.groupValues?.getOrNull(1)?.trim('"')
            val wep = Regex("<string name=\"WEPKeys\">(.*?)</string>").find(block)?.groupValues?.getOrNull(1)?.trim('"')
            val hidden = Regex("<boolean name=\"HiddenSSID\" value=\"(true|false)\"/>").find(block)?.groupValues?.getOrNull(1) == "true"
            if (!ssid.isNullOrBlank()) {
                val security = when {
                    !wep.isNullOrBlank() -> "WEP"
                    !psk.isNullOrBlank() -> "WPA"
                    else -> "nopass"
                }
                val password = when {
                    security == "WEP" -> wep
                    security == "WPA" -> psk
                    else -> null
                }
                sink[ssid] = WifiEntry(ssid, security, password)
            }
        }
    }

    private fun parseWpaSupplicant(text: String, sink: MutableMap<String, WifiEntry>) {
        // Parse blocks: network={ ... }
        val blocks = Regex("network=\\{[\\s\\S]*?\\}").findAll(text)
        for (m in blocks) {
            val block = m.value
            val ssid = Regex("ssid=\"(.*?)\"").find(block)?.groupValues?.getOrNull(1)
            if (ssid.isNullOrBlank()) continue
            val psk = Regex("psk=\"(.*?)\"").find(block)?.groupValues?.getOrNull(1)
            val wep = Regex("wep_key0=(.*)").find(block)?.groupValues?.getOrNull(1)
            val keyMgmt = Regex("key_mgmt=(.*)").find(block)?.groupValues?.getOrNull(1)
            val security = when {
                !wep.isNullOrBlank() -> "WEP"
                !psk.isNullOrBlank() -> "WPA"
                keyMgmt?.contains("NONE") == true -> "nopass"
                else -> "WPA"
            }
            val password = when {
                security == "WEP" -> wep?.trim('"')
                security == "WPA" -> psk?.trim('"')
                else -> null
            }
            sink[ssid] = WifiEntry(ssid, security, password)
        }
    }

    private fun autoFillFromConfiguredNetworkPreQ(ssid: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return
        try {
            val wifiManager = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            val config = wifiManager?.configuredNetworks?.firstOrNull { it.SSID?.trim('"') == ssid }
            if (config != null) {
                val (security, password) = deriveSecurityAndPassword(config)
                when (security) {
                    "WEP" -> spinnerSecurity.setSelection(2)
                    "WPA" -> spinnerSecurity.setSelection(1)
                    else -> spinnerSecurity.setSelection(0)
                }
                if (!password.isNullOrEmpty()) {
                    inputPassword.setText(password)
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun deriveSecurityAndPassword(config: android.net.wifi.WifiConfiguration): Pair<String, String?> {
        val wepKeys = config.wepKeys
        if (wepKeys != null) {
            val key = wepKeys.firstOrNull { !it.isNullOrBlank() }
            if (!key.isNullOrBlank()) return Pair("WEP", stripQuotes(key))
        }
        val psk = config.preSharedKey
        if (!psk.isNullOrBlank()) return Pair("WPA", stripQuotes(psk))
        return Pair("nopass", null)
    }

    private fun stripQuotes(text: String?): String? {
        return text?.let { sanitizeText(it) }
    }

    private fun sanitizeText(raw: String): String {
        var s = raw.trim().trim('"')
        s = s.replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&#39;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        // Remove stray trailing/leading quotes again after decoding
        s = s.trim().trim('"')
        return s
    }

    private fun setupSecuritySpinner() {
        val items = listOf(
            getString(R.string.open),
            getString(R.string.wpa_wpa2),
            getString(R.string.wep)
        )
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        spinnerSecurity.adapter = adapter
        spinnerSecurity.setSelection(1)
    }

    private fun ensurePermissionsAndAutoFill() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES)
                != PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.NEARBY_WIFI_DEVICES
            }
        }
        if (needed.isNotEmpty()) {
            requestPermissionLauncher.launch(needed.toTypedArray())
        } else {
            fillCurrentWifiIfPossible()
        }
    }

    private fun fillCurrentWifiIfPossible() {
        try {
            val wifiManager = applicationContext.getSystemService(android.net.wifi.WifiManager::class.java)
            val info = wifiManager?.connectionInfo
            val ssid = info?.ssid?.trim('"')
            if (!ssid.isNullOrBlank() && ssid != "<unknown ssid>") {
                inputSsid.setText(ssid)
            } else {
                toast("SSID bulunamadı, manuel girin")
            }
        } catch (e: Exception) {
            toast("SSID okunamadı: ${e.message}")
        }
    }

    private fun generateQr() {
        val ssid = inputSsid.text.toString().trim()
        val password = inputPassword.text.toString()
        val hidden = checkboxHidden.isChecked
        val securityIndex = spinnerSecurity.selectedItemPosition
        val type = when (securityIndex) {
            0 -> "nopass"
            1 -> "WPA"
            2 -> "WEP"
            else -> "WPA"
        }

        if (ssid.isBlank()) {
            toast("SSID gerekli")
            return
        }

        val wifiString = buildWifiQrString(ssid, password, type, hidden)
        qrBitmap = createQrBitmap(wifiString, 1024, 1024)
        imageQr.setImageBitmap(qrBitmap)
    }

    private fun buildWifiQrString(ssid: String, password: String, type: String, hidden: Boolean): String {
        val sb = StringBuilder()
        sb.append("WIFI:")
        sb.append("T:").append(escape(type)).append(';')
        sb.append("S:").append(escape(ssid)).append(';')
        if (type != "nopass") {
            sb.append("P:").append(escape(password)).append(';')
        }
        if (hidden) sb.append("H:true;")
        sb.append(';')
        return sb.toString()
    }

    private fun escape(text: String): String {
        return text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:")
    }

    private fun createQrBitmap(text: String, width: Int, height: Int): Bitmap {
        val hints = mapOf(
            EncodeHintType.MARGIN to 1
        )
        val bitMatrix: BitMatrix = MultiFormatWriter().encode(text, BarcodeFormat.QR_CODE, width, height, hints)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            val offset = y * width
            for (x in 0 until width) {
                pixels[offset + x] = if (bitMatrix[x, y]) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun shareQr() {
        val bmp = qrBitmap ?: run {
            toast("Önce QR oluştur")
            return
        }

        val uri = saveBitmapToCacheAndGetUri(bmp) ?: run {
            toast("Paylaşılamadı")
            return
        }

        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(intent, getString(R.string.share_qr)))
    }

    private fun saveBitmapToCacheAndGetUri(bitmap: Bitmap): Uri? {
        val filename = "wifi_qr_${System.currentTimeMillis()}.png"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val contentValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, filename)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                    put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/WifiQr")
                }
                val resolver = contentResolver
                val imageUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, contentValues)
                if (imageUri != null) {
                    val out = resolver.openOutputStream(imageUri)
                    if (out != null) {
                        out.use { stream ->
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
                        }
                    } else {
                        return null
                    }
                }
                imageUri
            } else {
                val imagesDir = java.io.File(cacheDir, "images").apply { mkdirs() }
                val imageFile = java.io.File(imagesDir, filename)
                java.io.FileOutputStream(imageFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                FileProvider.getUriForFile(this, packageName + ".fileprovider", imageFile)
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }
}


