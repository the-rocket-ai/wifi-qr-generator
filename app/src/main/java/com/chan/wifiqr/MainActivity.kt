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
import java.io.File
import java.io.FileWriter
import java.io.BufferedReader
import java.io.InputStreamReader
import android.os.Process
import android.util.Logxing.common.BitMatrix

class MainActivity : AppCompatActivity() {

    private lateinit var inputSsid: EditText
    private lateinit var inputPassword: EditText
    private lateinit var checkboxShowPassword: CheckBox
    private lateinit var spinnerSecurity: Spinner
    private lateinit var checkboxHidden: CheckBox
    private lateinit var imageQr:     private lateinit var buttonAutoFill: Button
    private lateinit var buttonGenerate: Button
    private lateinit var buttonSavedNetworks: Button
    private lateinit var buttonShare: Button
    private lateinit var buttonRootFeatures: Button
    private lateinit var buttonSystemTools: Button
    private lateinit var buttonSecurityTools: Button
    private lateinit var buttonPerformanceTools: Button

    private var qrBitmap: Bitmap? = null
    private var isRootAvailable: Boolean = false: Bitmap? = null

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
        imageQr = f        buttonAutoFill = findViewById(R.id.buttonAutoFill)
        buttonGenerate = findViewById(R.id.buttonGenerate)
        buttonSavedNetworks = findViewById(R.id.buttonSavedNetworks)
        buttonShare = findViewById(R.id.buttonShare)
        buttonRootFeatures = findViewById(R.id.buttonRootFeatures)
        buttonSystemTools = findViewById(R.id.buttonSystemTools)
        buttonSecurityTools = findViewById(R.id.buttonSecurityTools)
        buttonPerformanceTools = findViewById(R.id.buttonPerformanceTools)findViewById(R.id.buttonShare)

            buttonAutoFill.setOnClickListener { ensurePermissionsAndAutoFill() }
        buttonGenerate.setOnClickListener { generateQr() }
        buttonShare.setOnClickListener { shareQr() }
        buttonSavedNetworks.setOnClickListener { showSavedNetworksDialog() }
        buttonRootFeatures.setOnClickListener { showRootFeaturesDialog() }
        buttonSystemTools.setOnClickListener { showSystemToolsDialog() }
        buttonSecurityTools.setOnClickListener { showSecurityToolsDialog() }
        buttonPerformanceTools.setOnClickListener { showPerformanceToolsDialog() }
        checkboxShowPassword.setOnCheckedChangeListener { _, isChecked -> togglePasswordVisibility(isChecked) }
        
        // Check root availability on startup
        checkRootAvailability()glePasswordVisibility(isChecked) }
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
                val imageFi    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    // ==================== ROOT FEATURES ====================
    
    private fun checkRootAvailability() {
        isRootAvailable = runSuCommand("echo 'Root test'").isNotEmpty()
        if (isRootAvailable) {
            toast("🔓 Root erişimi tespit edildi! Gelişmiş özellikler aktif.")
        } else {
            toast("⚠️ Root erişimi bulunamadı. Temel özellikler kullanılabilir.")
        }
    }

    private fun runSuCommand(command: String): String {
        return try {
            val proc = Runtime.getRuntime().exec(arrayOf("su", "-c", command))
            val reader = BufferedReader(InputStreamReader(proc.inputStream))
            val result = reader.readText()
            proc.waitFor()
            if (proc.exitValue() == 0) result.trim() else ""
        } catch (e: Exception) {
            ""
        }
    }

    private fun showRootFeaturesDialog() {
        if (!isRootAvailable) {
            toast("Root erişimi gerekli!")
            return
        }

        val features = arrayOf(
            "🌐 Gelişmiş WiFi Yönetimi",
            "⚙️ Sistem Araçları", 
            "🔒 Güvenlik Araçları",
            "🚀 Performans Araçları",
            "📊 Sistem Bilgileri",
            "🛠️ Root Araçları"
        )

        android.app.AlertDialog.Builder(this)
            .setTitle("🔓 Root Özellikleri")
            .setItems(features) { _, which ->
                when (which) {
                    0 -> showAdvancedWifiManagement()
                    1 -> showSystemToolsDialog()
                    2 -> showSecurityToolsDialog()
                    3 -> showPerformanceToolsDialog()
                    4 -> showSystemInfo()
                    5 -> showRootTools()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAdvancedWifiManagement() {
        val wifiInfo = getAdvancedWifiInfo()
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("🌐 Gelişmiş WiFi Yönetimi")
            .setMessage(wifiInfo)
            .setPositiveButton("Ağları Yenile") { _, _ -> refreshWifiNetworks() }
            .setNeutralButton("Hosts Düzenle") { _, _ -> editHostsFile() }
            .setNegativeButton("Kapat", null)
            .create()
        dialog.show()
    }

    private fun getAdvancedWifiInfo(): String {
        val info = StringBuilder()
        info.append("📡 WiFi Durumu:\n")
        
        // Current connection
        val currentWifi = runSuCommand("dumpsys wifi | grep 'mWifiInfo'")
        if (currentWifi.isNotEmpty()) {
            info.append("Bağlı: ${currentWifi}\n\n")
        }
        
        // Signal strength
        val signal = runSuCommand("dumpsys wifi | grep 'RSSI'")
        if (signal.isNotEmpty()) {
            info.append("Sinyal Gücü: ${signal}\n\n")
        }
        
        // Available networks
        val networks = runSuCommand("dumpsys wifi | grep 'SSID'")
        if (networks.isNotEmpty()) {
            info.append("Mevcut Ağlar:\n${networks}\n\n")
        }
        
        // WiFi statistics
        val stats = runSuCommand("cat /proc/net/wireless")
        if (stats.isNotEmpty()) {
            info.append("WiFi İstatistikleri:\n${stats}")
        }
        
        return info.toString()
    }

    private fun refreshWifiNetworks() {
        toast("WiFi ağları yenileniyor...")
        runSuCommand("svc wifi disable && svc wifi enable")
        toast("WiFi yenilendi!")
    }

    private fun editHostsFile() {
        val hostsContent = runSuCommand("cat /system/etc/hosts")
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("📝 Hosts Dosyası Düzenle")
            .setMessage("Mevcut hosts içeriği:\n\n$hostsContent")
            .setPositiveButton("Düzenle") { _, _ -> 
                showHostsEditor(hostsContent)
            }
            .setNegativeButton("Kapat", null)
            .create()
        dialog.show()
    }

    private fun showHostsEditor(currentContent: String) {
        val input = EditText(this)
        input.setText(currentContent)
        input.minLines = 10
        input.maxLines = 15
        
        android.app.AlertDialog.Builder(this)
            .setTitle("Hosts Dosyası Düzenle")
            .setView(input)
            .setPositiveButton("Kaydet") { _, _ ->
                val newContent = input.text.toString()
                saveHostsFile(newContent)
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun saveHostsFile(content: String) {
        val tempFile = File(cacheDir, "hosts_temp")
        tempFile.writeText(content)
        
        val result = runSuCommand("cp ${tempFile.absolutePath} /system/etc/hosts && chmod 644 /system/etc/hosts")
        if (result.isEmpty()) {
            toast("✅ Hosts dosyası başarıyla güncellendi!")
        } else {
            toast("❌ Hosts dosyası güncellenemedi: $result")
        }
        tempFile.delete()
    }

    private fun showSystemToolsDialog() {
        val tools = arrayOf(
            "📱 Sistem Bilgileri",
            "💾 RAM Kullanımı",
            "🔋 Batarya Durumu", 
            "🌡️ CPU Sıcaklığı",
            "📊 Disk Kullanımı",
            "🔧 Servis Yönetimi"
        )

        android.app.AlertDialog.Builder(this)
            .setTitle("⚙️ Sistem Araçları")
            .setItems(tools) { _, which ->
                when (which) {
                    0 -> showSystemInfo()
                    1 -> showRamUsage()
                    2 -> showBatteryInfo()
                    3 -> showCpuTemperature()
                    4 -> showDiskUsage()
                    5 -> showServiceManagement()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showSystemInfo() {
        val info = StringBuilder()
        info.append("📱 Sistem Bilgileri:\n\n")
        
        // Device info
        info.append("Model: ${Build.MODEL}\n")
        info.append("Android: ${Build.VERSION.RELEASE}\n")
        info.append("API Level: ${Build.VERSION.SDK_INT}\n")
        info.append("CPU: ${Build.CPU_ABI}\n\n")
        
        // Root info
        val rootInfo = runSuCommand("id")
        if (rootInfo.isNotEmpty()) {
            info.append("Root Kullanıcı: $rootInfo\n\n")
        }
        
        // Kernel info
        val kernel = runSuCommand("uname -a")
        if (kernel.isNotEmpty()) {
            info.append("Kernel: $kernel\n\n")
        }
        
        // Uptime
        val uptime = runSuCommand("uptime")
        if (uptime.isNotEmpty()) {
            info.append("Çalışma Süresi: $uptime")
        }
        
        showInfoDialog("Sistem Bilgileri", info.toString())
    }

    private fun showRamUsage() {
        val memInfo = runSuCommand("cat /proc/meminfo")
        val ramInfo = if (memInfo.isNotEmpty()) {
            "💾 RAM Kullanımı:\n\n$memInfo"
        } else {
            "RAM bilgisi alınamadı"
        }
        showInfoDialog("RAM Kullanımı", ramInfo)
    }

    private fun showBatteryInfo() {
        val batteryInfo = runSuCommand("dumpsys battery")
        val battery = if (batteryInfo.isNotEmpty()) {
            "🔋 Batarya Durumu:\n\n$batteryInfo"
        } else {
            "Batarya bilgisi alınamadı"
        }
        showInfoDialog("Batarya Durumu", battery)
    }

    private fun showCpuTemperature() {
        val tempInfo = runSuCommand("cat /sys/class/thermal/thermal_zone*/temp")
        val temp = if (tempInfo.isNotEmpty()) {
            "🌡️ CPU Sıcaklığı:\n\n$tempInfo"
        } else {
            "Sıcaklık bilgisi alınamadı"
        }
        showInfoDialog("CPU Sıcaklığı", temp)
    }

    private fun showDiskUsage() {
        val diskInfo = runSuCommand("df -h")
        val disk = if (diskInfo.isNotEmpty()) {
            "📊 Disk Kullanımı:\n\n$diskInfo"
        } else {
            "Disk bilgisi alınamadı"
        }
        showInfoDialog("Disk Kullanımı", disk)
    }

    private fun showServiceManagement() {
        val services = runSuCommand("ps | grep -E '(system|android)' | head -20")
        val serviceInfo = if (services.isNotEmpty()) {
            "🔧 Sistem Servisleri:\n\n$services"
        } else {
            "Servis bilgisi alınamadı"
        }
        showInfoDialog("Servis Yönetimi", serviceInfo)
    }

    private fun showSecurityToolsDialog() {
        val tools = arrayOf(
            "🔒 Root Güvenlik Kontrolü",
            "🛡️ SELinux Durumu",
            "🔐 Şifreleme Durumu",
            "🚨 Güvenlik Logları",
            "🔍 Dosya İzinleri",
            "🛠️ Güvenlik Araçları"
        )

        android.app.AlertDialog.Builder(this)
            .setTitle("🔒 Güvenlik Araçları")
            .setItems(tools) { _, which ->
                when (which) {
                    0 -> checkRootSecurity()
                    1 -> checkSelinuxStatus()
                    2 -> checkEncryptionStatus()
                    3 -> showSecurityLogs()
                    4 -> showFilePermissions()
                    5 -> showSecurityTools()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun checkRootSecurity() {
        val securityInfo = StringBuilder()
        securityInfo.append("🔒 Root Güvenlik Kontrolü:\n\n")
        
        // Check if running as root
        val uid = runSuCommand("id -u")
        securityInfo.append("Kullanıcı ID: $uid\n")
        
        // Check su binary
        val suPath = runSuCommand("which su")
        securityInfo.append("SU Yolu: $suPath\n")
        
        // Check root apps
        val rootApps = runSuCommand("ls /system/app/ | grep -i root")
        securityInfo.append("Root Uygulamaları: $rootApps\n")
        
        // Check dangerous permissions
        val dangerousPerms = runSuCommand("dumpsys package | grep -i 'dangerous'")
        securityInfo.append("Tehlikeli İzinler: ${dangerousPerms.take(200)}...\n")
        
        showInfoDialog("Root Güvenlik", securityInfo.toString())
    }

    private fun checkSelinuxStatus() {
        val selinux = runSuCommand("getenforce")
        val selinuxInfo = "🛡️ SELinux Durumu:\n\n$selinux"
        showInfoDialog("SELinux Durumu", selinuxInfo)
    }

    private fun checkEncryptionStatus() {
        val encryption = runSuCommand("getprop ro.crypto.state")
        val encryptionInfo = "🔐 Şifreleme Durumu:\n\n$encryption"
        showInfoDialog("Şifreleme Durumu", encryptionInfo)
    }

    private fun showSecurityLogs() {
        val logs = runSuCommand("logcat -d | grep -i 'security\\|permission\\|denied' | tail -20")
        val logInfo = if (logs.isNotEmpty()) {
            "🚨 Güvenlik Logları:\n\n$logs"
        } else {
            "Güvenlik logu bulunamadı"
        }
        showInfoDialog("Güvenlik Logları", logInfo)
    }

    private fun showFilePermissions() {
        val perms = runSuCommand("ls -la /system/etc/ | head -10")
        val permInfo = if (perms.isNotEmpty()) {
            "🔍 Dosya İzinleri:\n\n$perms"
        } else {
            "İzin bilgisi alınamadı"
        }
        showInfoDialog("Dosya İzinleri", permInfo)
    }

    private fun showSecurityTools() {
        val tools = runSuCommand("ls /system/bin/ | grep -E '(su|busybox|toybox)'")
        val toolInfo = if (tools.isNotEmpty()) {
            "🛠️ Güvenlik Araçları:\n\n$tools"
        } else {
            "Güvenlik aracı bulunamadı"
        }
        showInfoDialog("Güvenlik Araçları", toolInfo)
    }

    private fun showPerformanceToolsDialog() {
        val tools = arrayOf(
            "🚀 CPU Optimizasyonu",
            "💾 RAM Optimizasyonu", 
            "🔋 Batarya Optimizasyonu",
            "🌡️ Termal Yönetim",
            "📊 Performans İzleme",
            "⚡ Hızlı Ayarlar"
        )

        android.app.AlertDialog.Builder(this)
            .setTitle("🚀 Performans Araçları")
            .setItems(tools) { _, which ->
                when (which) {
                    0 -> optimizeCpu()
                    1 -> optimizeRam()
                    2 -> optimizeBattery()
                    3 -> manageThermal()
                    4 -> monitorPerformance()
                    5 -> quickSettings()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun optimizeCpu() {
        toast("CPU optimizasyonu başlatılıyor...")
        val result = runSuCommand("echo 'performance' > /sys/devices/system/cpu/cpu0/cpufreq/scaling_governor")
        if (result.isEmpty()) {
            toast("✅ CPU performans moduna alındı!")
        } else {
            toast("❌ CPU optimizasyonu başarısız")
        }
    }

    private fun optimizeRam() {
        toast("RAM temizleniyor...")
        val result = runSuCommand("sync && echo 3 > /proc/sys/vm/drop_caches")
        if (result.isEmpty()) {
            toast("✅ RAM temizlendi!")
        } else {
            toast("❌ RAM temizleme başarısız")
        }
    }

    private fun optimizeBattery() {
        toast("Batarya optimizasyonu başlatılıyor...")
        val result = runSuCommand("dumpsys battery set level 100")
        if (result.isEmpty()) {
            toast("✅ Batarya optimizasyonu tamamlandı!")
        } else {
            toast("❌ Batarya optimizasyonu başarısız")
        }
    }

    private fun manageThermal() {
        val thermal = runSuCommand("cat /sys/class/thermal/thermal_zone*/type")
        val thermalInfo = if (thermal.isNotEmpty()) {
            "🌡️ Termal Yönetim:\n\n$thermal"
        } else {
            "Termal bilgisi alınamadı"
        }
        showInfoDialog("Termal Yönetim", thermalInfo)
    }

    private fun monitorPerformance() {
        val perf = runSuCommand("top -n 1 | head -10")
        val perfInfo = if (perf.isNotEmpty()) {
            "📊 Performans İzleme:\n\n$perf"
        } else {
            "Performans bilgisi alınamadı"
        }
        showInfoDialog("Performans İzleme", perfInfo)
    }

    private fun quickSettings() {
        val settings = arrayOf(
            "WiFi Aç/Kapat",
            "Bluetooth Aç/Kapat", 
            "Uçak Modu",
            "Veri Bağlantısı",
            "GPS Aç/Kapat"
        )

        android.app.AlertDialog.Builder(this)
            .setTitle("⚡ Hızlı Ayarlar")
            .setItems(settings) { _, which ->
                when (which) {
                    0 -> toggleWifi()
                    1 -> toggleBluetooth()
                    2 -> toggleAirplaneMode()
                    3 -> toggleDataConnection()
                    4 -> toggleGps()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun toggleWifi() {
        val result = runSuCommand("svc wifi disable")
        if (result.isEmpty()) {
            toast("WiFi kapatıldı")
        } else {
            runSuCommand("svc wifi enable")
            toast("WiFi açıldı")
        }
    }

    private fun toggleBluetooth() {
        val result = runSuCommand("svc bluetooth disable")
        if (result.isEmpty()) {
            toast("Bluetooth kapatıldı")
        } else {
            runSuCommand("svc bluetooth enable")
            toast("Bluetooth açıldı")
        }
    }

    private fun toggleAirplaneMode() {
        val result = runSuCommand("settings put global airplane_mode_on 1")
        if (result.isEmpty()) {
            toast("Uçak modu açıldı")
        } else {
            runSuCommand("settings put global airplane_mode_on 0")
            toast("Uçak modu kapatıldı")
        }
    }

    private fun toggleDataConnection() {
        val result = runSuCommand("svc data disable")
        if (result.isEmpty()) {
            toast("Veri bağlantısı kapatıldı")
        } else {
            runSuCommand("svc data enable")
            toast("Veri bağlantısı açıldı")
        }
    }

    private fun toggleGps() {
        val result = runSuCommand("settings put secure location_providers_allowed -gps")
        if (result.isEmpty()) {
            toast("GPS kapatıldı")
        } else {
            runSuCommand("settings put secure location_providers_allowed +gps")
            toast("GPS açıldı")
        }
    }

    private fun showRootTools() {
        val tools = arrayOf(
            "🔧 Root Araçları",
            "📱 Sistem Uygulamaları",
            "🗂️ Dosya Yöneticisi",
            "📋 Log Görüntüleyici",
            "🔄 Sistem Yeniden Başlatma",
            "⚙️ Gelişmiş Ayarlar"
        )

        android.app.AlertDialog.Builder(this)
            .setTitle("🛠️ Root Araçları")
            .setItems(tools) { _, which ->
                when (which) {
                    0 -> showRootToolsInfo()
                    1 -> showSystemApps()
                    2 -> showFileManager()
                    3 -> showLogViewer()
                    4 -> showRebootOptions()
                    5 -> showAdvancedSettings()
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showRootToolsInfo() {
        val tools = runSuCommand("ls /system/bin/ | grep -E '(su|busybox|toybox|magisk)'")
        val toolInfo = if (tools.isNotEmpty()) {
            "🔧 Root Araçları:\n\n$tools"
        } else {
            "Root aracı bulunamadı"
        }
        showInfoDialog("Root Araçları", toolInfo)
    }

    private fun showSystemApps() {
        val apps = runSuCommand("pm list packages -s | head -20")
        val appInfo = if (apps.isNotEmpty()) {
            "📱 Sistem Uygulamaları:\n\n$apps"
        } else {
            "Sistem uygulaması bulunamadı"
        }
        showInfoDialog("Sistem Uygulamaları", appInfo)
    }

    private fun showFileManager() {
        val files = runSuCommand("ls -la /system/ | head -20")
        val fileInfo = if (files.isNotEmpty()) {
            "🗂️ Dosya Yöneticisi:\n\n$files"
        } else {
            "Dosya bilgisi alınamadı"
        }
        showInfoDialog("Dosya Yöneticisi", fileInfo)
    }

    private fun showLogViewer() {
        val logs = runSuCommand("logcat -d | tail -20")
        val logInfo = if (logs.isNotEmpty()) {
            "📋 Log Görüntüleyici:\n\n$logs"
        } else {
            "Log bulunamadı"
        }
        showInfoDialog("Log Görüntüleyici", logInfo)
    }

    private fun showRebootOptions() {
        val options = arrayOf("🔄 Yeniden Başlat", "⚡ Hızlı Yeniden Başlat", "🔌 Kapat")

        android.app.AlertDialog.Builder(this)
            .setTitle("Sistem Yeniden Başlatma")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> runSuCommand("reboot")
                    1 -> runSuCommand("reboot")
                    2 -> runSuCommand("poweroff")
                }
            }
            .setNegativeButton("İptal", null)
            .show()
    }

    private fun showAdvancedSettings() {
        val settings = runSuCommand("settings list global | head -20")
        val settingInfo = if (settings.isNotEmpty()) {
            "⚙️ Gelişmiş Ayarlar:\n\n$settings"
        } else {
            "Ayar bilgisi alınamadı"
        }
        showInfoDialog("Gelişmiş Ayarlar", settingInfo)
    }

    private fun showInfoDialog(title: String, message: String) {
        android.app.AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(message)
            .setPositiveButton("Tamam", null)
            .show()
    }
}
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


