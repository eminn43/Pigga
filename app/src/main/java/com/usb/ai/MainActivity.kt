package com.usb.ai

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.mediapipe.tasks.genai.llminference.LlmInference
import java.io.File
import java.io.FileOutputStream
import kotlin.concurrent.thread

class MainActivity : AppCompatActivity() {

    private var llmInference: LlmInference? = null
    private lateinit var chatHistory: TextView
    private lateinit var promptInput: EditText
    private lateinit var sendBtn: Button
    private lateinit var statusText: TextView

    // İlk kurulumda USB klasörüne kalıcı erişim izni almak için
    private val openFolderLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            result.data?.data?.let { uri ->
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
                getSharedPreferences("pigga", MODE_PRIVATE)
                    .edit().putString("usb_uri", uri.toString()).apply()
                loadModelFromSavedUsb()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setupUi()
        handleUsbTrigger()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleUsbTrigger()
    }

    private fun setupUi() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 48, 32, 32)
        }

        statusText = TextView(this).apply {
            text = "USB bekleniyor..."
            textSize = 14f
        }

        val selectUsbBtn = Button(this).apply {
            text = "USB Klasörünü Tanıt (İlk Sefer)"
            setOnClickListener {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
                openFolderLauncher.launch(intent)
            }
        }

        val scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        chatHistory = TextView(this).apply { textSize = 16f }
        scrollView.addView(chatHistory)

        val inputRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        promptInput = EditText(this).apply {
            hint = "Mesaj yaz..."
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            isEnabled = false
        }
        sendBtn = Button(this).apply {
            text = "Gönder"
            isEnabled = false
            setOnClickListener { sendMessage() }
        }
        inputRow.addView(promptInput)
        inputRow.addView(sendBtn)

        layout.addView(statusText)
        layout.addView(selectUsbBtn)
        layout.addView(scrollView)
        layout.addView(inputRow)
        setContentView(layout)
    }

    private fun handleUsbTrigger() {
        val savedUri = getSharedPreferences("pigga", MODE_PRIVATE).getString("usb_uri", null)
        if (savedUri == null) {
            statusText.text = "Lütfen yukarıdan USB belleğin içindeki klasörü 1 kez seçin."
        } else {
            loadModelFromSavedUsb()
        }
    }

    private fun loadModelFromSavedUsb() {
        val savedUriStr = getSharedPreferences("pigga", MODE_PRIVATE).getString("usb_uri", null) ?: return
        statusText.text = "USB'den AI modeli RAM'e yükleniyor, bekleyin..."

        thread {
            try {
                val treeUri = Uri.parse(savedUriStr)
                val childrenUri = android.provider.DocumentsContract.buildChildDocumentsUriUsingTree(
                    treeUri, android.provider.DocumentsContract.getTreeDocumentId(treeUri)
                )
                var modelUri: Uri? = null
                contentResolver.query(childrenUri, arrayOf(
                    android.provider.DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                    android.provider.DocumentsContract.Document.COLUMN_DISPLAY_NAME
                ), null, null, null)?.use { cursor ->
                    while (cursor.moveToNext()) {
                        val name = cursor.getString(1)
                        if (name.endsWith(".bin") || name.endsWith(".task")) {
                            modelUri = android.provider.DocumentsContract.buildDocumentUriUsingTree(
                                treeUri, cursor.getString(0)
                            )
                            break
                        }
                    }
                }

                if (modelUri == null) {
                    runOnUiThread { statusText.text = "USB'de .bin veya .task model dosyası bulunamadı!" }
                    return@thread
                }

                // MediaPipe doğrudan dosya yolu istediği için hızlı önbelleğe kopyalanır
                val localModelFile = File(cacheDir, "active_model.bin")
                if (!localModelFile.exists() || localModelFile.length() == 0L) {
                    contentResolver.openInputStream(modelUri!!)?.use { input ->
                        FileOutputStream(localModelFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                }

                val options = LlmInference.LlmInferenceOptions.builder()
                    .setModelPath(localModelFile.absolutePath)
                    .setMaxTokens(512)
                    .build()

                llmInference = LlmInference.createFromOptions(this, options)

                runOnUiThread {
                    statusText.text = "Pigga AI Hazır! (Çevrimdışı)"
                    promptInput.isEnabled = true
                    sendBtn.isEnabled = true
                }
            } catch (e: Exception) {
                runOnUiThread { statusText.text = "Hata: ${e.message}" }
            }
        }
    }

    private fun sendMessage() {
        val text = promptInput.text.toString().trim()
        if (text.isEmpty() || llmInference == null) return

        chatHistory.append("\nSen: $text\n")
        promptInput.text.clear()
        sendBtn.isEnabled = false
        statusText.text = "Düşünüyor..."

        thread {
            val response = llmInference?.generateResponse(text) ?: "Yanıt üretilemedi."
            runOnUiThread {
                chatHistory.append("Pigga AI: $response\n")
                statusText.text = "Pigga AI Hazır!"
                sendBtn.isEnabled = true
            }
        }
    }
}
