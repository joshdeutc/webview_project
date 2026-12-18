package com.jo.notubeplayer

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.util.Log
import android.webkit.JavascriptInterface
import androidx.core.content.ContextCompat
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Contrôleur vocal "mode appel" (Push-to-Talk par maintien) pour Antigravity Remote :
 * - Capture micro forcée sur le micro interne du téléphone (TYPE_BUILTIN_MIC) via AudioRecord +
 *   EXTRA_AUDIO_SOURCE (API 33+) tout en gardant la sortie audio TTS en A2DP haute qualité
 *   dans le casque Bluetooth (AudioAttributes.USAGE_MEDIA, jamais en mode SCO/HFP).
 * - Injection JS du prompt dans la WebView Antigravity + détection de fin de réponse IA.
 * - Lecture vocale française via TextToSpeech natif Android.
 */
class AntigravityVoiceController(
    private val context: Context,
    private val callbacks: Callbacks
) : TextToSpeech.OnInitListener {

    enum class State {
        IDLE,
        LISTENING,
        PROCESSING_SPEECH,
        WAITING_AI,
        SPEAKING
    }

    interface Callbacks {
        fun onVoiceStateChanged(state: State, statusText: String)
        fun onPartialTranscript(text: String)
        fun onPromptReadyToSend(prompt: String)
        fun onVoiceError(message: String)
        fun onNeedMicPermission()
        fun onDebugLogsChanged(logsText: String)
    }

    companion object {
        private const val TAG = "NTP_VOICE"
        private const val SAMPLE_RATE = 16000
        private const val MAX_DEBUG_LOGS = 35
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val debugLogs = ArrayDeque<String>()
    private val logLock = Any()

    private fun logDebug(msg: String) {
        Log.i(TAG, msg)
        val ts = java.text.SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(java.util.Date())
        val line = "[$ts] $msg"
        val snapshot: String
        synchronized(logLock) {
            debugLogs.addFirst(line)
            while (debugLogs.size > MAX_DEBUG_LOGS) {
                debugLogs.removeLast()
            }
            snapshot = debugLogs.joinToString("\n")
        }
        mainHandler.post {
            callbacks.onDebugLogsChanged(snapshot)
        }
    }

    fun getDebugLogsSnapshot(): String {
        synchronized(logLock) {
            return if (debugLogs.isEmpty()) "Aucun log vocal pour le moment." else debugLogs.joinToString("\n")
        }
    }

    fun clearDebugLogs() {
        synchronized(logLock) {
            debugLogs.clear()
        }
        callbacks.onDebugLogsChanged("Logs effacés.")
    }

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    var autoSpeakEnabled: Boolean = true

    private var isHolding = false
    private var usingAudioPipe = false
    private var pipeSupported = true
    private var lastPartialText = ""
    private val isStreamingAudio = AtomicBoolean(false)
    private var activeAudioRecord: AudioRecord? = null
    private var activeWriteFd: ParcelFileDescriptor? = null
    private var activeStreamThread: Thread? = null

    init {
        tts = TextToSpeech(context.applicationContext, this)
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            val langResult = tts?.setLanguage(Locale.FRENCH)
            ttsReady = langResult != TextToSpeech.LANG_MISSING_DATA &&
                langResult != TextToSpeech.LANG_NOT_SUPPORTED
            if (!ttsReady) {
                tts?.language = Locale.getDefault()
                ttsReady = true
            }
            logDebug("TTS init OK (fr_support=$ttsReady, lang=${tts?.language})")
            tts?.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            tts?.setSpeechRate(1.08f)
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    logDebug("TTS start utterance=$utteranceId")
                    mainHandler.post {
                        callbacks.onVoiceStateChanged(State.SPEAKING, "🔊 Antigravity parle…")
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId?.startsWith("last_") == true) {
                        logDebug("TTS done")
                        mainHandler.post {
                            callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Maintenir pour parler")
                        }
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    logDebug("TTS error utterance=$utteranceId")
                    mainHandler.post {
                        callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Maintenir pour parler")
                    }
                }
            })
        } else {
            logDebug("TTS init FAILED status=$status")
        }
    }

    fun startHoldToTalk() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            logDebug("RECORD_AUDIO manquant -> demande permission")
            callbacks.onNeedMicPermission()
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            logDebug("SpeechRecognizer indisponible")
            callbacks.onVoiceError("Reconnaissance vocale indisponible sur cet appareil.")
            return
        }

        stopSpeaking()
        cleanupAudioPipe()
        destroyRecognizer()

        isHolding = true
        lastPartialText = ""
        ensureMediaAudioRouting()

        val recognizer = SpeechRecognizer.createSpeechRecognizer(context.applicationContext)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(createRecognitionListener())

        val startedWithBuiltInMic = if (pipeSupported) tryStartWithBuiltInMicPipe(recognizer) else false
        logDebug("Hold start: pipeBuiltInMic=$startedWithBuiltInMic sdk=${Build.VERSION.SDK_INT}")
        if (!startedWithBuiltInMic) {
            usingAudioPipe = false
            recognizer.startListening(createBaseRecognizerIntent())
        }
        callbacks.onVoiceStateChanged(State.LISTENING, "🎙️ Parlez… (relâchez pour envoyer)")
    }

    fun releaseHoldToTalk() {
        if (!isHolding) return
        isHolding = false
        logDebug("Hold release (usingPipe=$usingAudioPipe, partialLen=${lastPartialText.length})")
        callbacks.onVoiceStateChanged(State.PROCESSING_SPEECH, "⏳ Finalisation…")

        if (usingAudioPipe) {
            // Arrête AudioRecord et ferme le tube d'écriture -> EOF immédiat pour SpeechRecognizer
            stopAudioPipe()
        }
        try {
            speechRecognizer?.stopListening()
        } catch (e: Exception) {
            logDebug("stopListening err: ${e.message}")
        }
    }

    fun cancelAll() {
        isHolding = false
        stopAudioPipe()
        destroyRecognizer()
        stopSpeaking()
        callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Maintenir pour parler")
    }

    fun stopSpeaking() {
        try {
            tts?.stop()
        } catch (_: Exception) {}
        if (!isHolding) {
            callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Maintenir pour parler")
        }
    }

    fun speakResponse(rawText: String) {
        if (!autoSpeakEnabled || !ttsReady) {
            callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Maintenir pour parler")
            return
        }
        val cleaned = rawText.trim()
        if (cleaned.isEmpty()) {
            callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Maintenir pour parler")
            return
        }

        ensureMediaAudioRouting()
        val maxLen = TextToSpeech.getMaxSpeechInputLength().coerceAtMost(3500)
        val chunks = splitIntoSpeechChunks(cleaned, maxLen)
        if (chunks.isEmpty()) return

        chunks.forEachIndexed { index, chunk ->
            val mode = if (index == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            val prefix = if (index == chunks.lastIndex) "last_" else "part_"
            val utteranceId = prefix + UUID.randomUUID().toString()
            tts?.speak(chunk, mode, null, utteranceId)
        }
    }

    fun notifyWaitingForAi() {
        callbacks.onVoiceStateChanged(State.WAITING_AI, "🤖 Antigravity réfléchit…")
    }

    fun destroy() {
        cancelAll()
        try {
            tts?.shutdown()
        } catch (_: Exception) {}
        tts = null
    }

    /**
     * Force la sortie audio sur Media/A2DP (jamais en mode appel HFP/SCO) pour éviter que le casque
     * bascule son micro médiocre ou passe en audio mono basse qualité.
     */
    @Suppress("DEPRECATION")
    private fun ensureMediaAudioRouting() {
        try {
            if (audioManager.mode != AudioManager.MODE_NORMAL) {
                audioManager.mode = AudioManager.MODE_NORMAL
            }
            if (audioManager.isBluetoothScoOn) {
                audioManager.isBluetoothScoOn = false
                audioManager.stopBluetoothSco()
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (audioManager.communicationDevice != null) {
                    audioManager.clearCommunicationDevice()
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "ensureMediaAudioRouting warning: ${e.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun tryStartWithBuiltInMicPipe(recognizer: SpeechRecognizer): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return false
        }
        val inputs = audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        val builtInMic = inputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            ?: return false

        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return false

        var readFd: ParcelFileDescriptor? = null
        var writeFd: ParcelFileDescriptor? = null
        var record: AudioRecord? = null

        return try {
            record = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf * 2
            )
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                return false
            }
            val routed = record.setPreferredDevice(builtInMic)
            Log.i(TAG, "AudioRecord pinned to TYPE_BUILTIN_MIC: routed=$routed")

            val pipe = ParcelFileDescriptor.createPipe()
            readFd = pipe[0]
            writeFd = pipe[1]

            activeAudioRecord = record
            activeWriteFd = writeFd
            usingAudioPipe = true
            isStreamingAudio.set(true)

            record.startRecording()

            val outStream = ParcelFileDescriptor.AutoCloseOutputStream(writeFd)
            val streamThread = Thread {
                val buffer = ByteArray(minBuf)
                try {
                    while (isStreamingAudio.get()) {
                        val read = record.read(buffer, 0, buffer.size)
                        if (read > 0) {
                            outStream.write(buffer, 0, read)
                        } else if (read < 0) {
                            break
                        }
                    }
                } catch (e: Exception) {
                    Log.d(TAG, "Audio pipe stream ended: ${e.message}")
                } finally {
                    try { outStream.flush() } catch (_: Exception) {}
                    try { outStream.close() } catch (_: Exception) {}
                    try { record.stop() } catch (_: Exception) {}
                    try { record.release() } catch (_: Exception) {}
                }
            }.apply {
                isDaemon = true
                name = "BuiltInMicPipeThread"
                start()
            }
            activeStreamThread = streamThread

            val intent = createBaseRecognizerIntent().apply {
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, SAMPLE_RATE)
            }
            recognizer.startListening(intent)
            try { readFd.close() } catch (_: Exception) {}
            true
        } catch (e: Exception) {
            Log.w(TAG, "Built-in mic pipe failed, falling back to default recognizer: ${e.message}")
            isStreamingAudio.set(false)
            try { readFd?.close() } catch (_: Exception) {}
            try { writeFd?.close() } catch (_: Exception) {}
            try { record?.release() } catch (_: Exception) {}
            activeAudioRecord = null
            activeWriteFd = null
            usingAudioPipe = false
            false
        }
    }

    private fun stopAudioPipe() {
        isStreamingAudio.set(false)
        try {
            activeAudioRecord?.stop()
        } catch (_: Exception) {}
        try {
            activeWriteFd?.close()
        } catch (_: Exception) {}
    }

    private fun cleanupAudioPipe() {
        stopAudioPipe()
        activeStreamThread = null
        activeAudioRecord = null
        activeWriteFd = null
        usingAudioPipe = false
    }

    private fun destroyRecognizer() {
        try {
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        } catch (_: Exception) {}
        speechRecognizer = null
    }

    private fun createBaseRecognizerIntent(): Intent {
        return Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "fr-FR")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000L)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 10_000L)
        }
    }

    private fun createRecognitionListener(): RecognitionListener {
        return object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                logDebug("STT onReadyForSpeech")
            }
            override fun onBeginningOfSpeech() {
                logDebug("STT onBeginningOfSpeech")
            }
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {
                logDebug("STT onEndOfSpeech")
            }

            override fun onPartialResults(partialResults: Bundle?) {
                val partial = partialResults
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    ?: return
                if (partial.isNotEmpty()) {
                    lastPartialText = partial
                    callbacks.onPartialTranscript(partial)
                }
            }

            override fun onResults(results: Bundle?) {
                cleanupAudioPipe()
                val text = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                    ?.ifEmpty { lastPartialText }
                    ?: lastPartialText

                logDebug("STT onResults: \"$text\"")
                if (text.isNotEmpty()) {
                    callbacks.onPromptReadyToSend(text)
                } else {
                    callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Maintenir pour parler")
                }
            }

            override fun onError(error: Int) {
                val wasUsingPipe = usingAudioPipe
                val partial = lastPartialText
                cleanupAudioPipe()
                val errName = when (error) {
                    SpeechRecognizer.ERROR_AUDIO -> "AUDIO"
                    SpeechRecognizer.ERROR_CLIENT -> "CLIENT"
                    SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "PERMS"
                    SpeechRecognizer.ERROR_NETWORK -> "NETWORK"
                    SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "NET_TIMEOUT"
                    SpeechRecognizer.ERROR_NO_MATCH -> "NO_MATCH"
                    SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "BUSY"
                    SpeechRecognizer.ERROR_SERVER -> "SERVER"
                    SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "SPEECH_TIMEOUT"
                    else -> "CODE_$error"
                }
                logDebug("STT onError=$errName ($error) pipe=$wasUsingPipe holding=$isHolding partial=\"$partial\"")

                // Si le service de reconnaissance rejette EXTRA_AUDIO_SOURCE avant tout résultat,
                // bascule automatiquement vers le mode standard pendant le maintien.
                if (wasUsingPipe && isHolding && partial.isEmpty() &&
                    (error == SpeechRecognizer.ERROR_CLIENT || error == SpeechRecognizer.ERROR_AUDIO)
                ) {
                    pipeSupported = false
                    logDebug("Bascule fallback STT standard (pipe désactivé)")
                    speechRecognizer?.startListening(createBaseRecognizerIntent())
                    return
                }

                if (!isHolding && partial.isNotEmpty()) {
                    callbacks.onPromptReadyToSend(partial)
                    return
                }

                isHolding = false
                if (error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) {
                    callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Aucune parole détectée")
                } else {
                    callbacks.onVoiceError("Erreur micro ($errName)")
                    callbacks.onVoiceStateChanged(State.IDLE, "🎙️ Maintenir pour parler")
                }
            }

            override fun onEvent(eventType: Int, params: Bundle?) {}
        }
    }

    private fun splitIntoSpeechChunks(text: String, maxLen: Int): List<String> {
        if (text.length <= maxLen) return listOf(text)
        val result = mutableListOf<String>()
        var remaining = text
        while (remaining.length > maxLen) {
            var cut = remaining.lastIndexOf('.', maxLen)
            if (cut < maxLen / 2) cut = remaining.lastIndexOf(' ', maxLen)
            if (cut <= 0) cut = maxLen
            result.add(remaining.substring(0, cut).trim())
            remaining = remaining.substring(cut).trim()
        }
        if (remaining.isNotEmpty()) result.add(remaining)
        return result
    }

    /**
     * Pont JS appelé par la page Antigravity Remote quand la réponse de l'IA est terminée.
     */
    inner class JsBridge {
        @JavascriptInterface
        fun onAssistantResponse(text: String?) {
            val clean = text?.trim() ?: return
            if (clean.isEmpty()) return
            logDebug("JS réponse IA (${clean.length} chars): ${clean.take(60)}…")
            mainHandler.post {
                speakResponse(clean)
            }
        }

        @JavascriptInterface
        fun onBridgeLog(msg: String?) {
            if (!msg.isNullOrBlank()) {
                logDebug("JS: $msg")
            }
        }
    }

    /**
     * Script injecté dans Antigravity Remote pour :
     * 1. Trouver la zone de saisie (y compris dans les Shadow DOM)
     * 2. Remplir et envoyer le prompt dicté
     * 3. Observer la nouvelle réponse de l'assistant et la lire dès qu'elle se stabilise
     */
    fun buildSendPromptJs(promptText: String): String {
        val escaped = org.json.JSONObject.quote(promptText)
        return """
            (function() {
                var prompt = $escaped;

                function queryAllDeep(selector, root) {
                    var out = [];
                    var scope = root || document;
                    try {
                        scope.querySelectorAll(selector).forEach(function(el) { out.push(el); });
                        scope.querySelectorAll('*').forEach(function(el) {
                            if (el.shadowRoot) {
                                out = out.concat(queryAllDeep(selector, el.shadowRoot));
                            }
                            if (el.tagName === 'IFRAME') {
                                try {
                                    if (el.contentDocument) {
                                        out = out.concat(queryAllDeep(selector, el.contentDocument));
                                    }
                                } catch(errIframe) {}
                            }
                        });
                    } catch(e) {}
                    return out;
                }

                function isVisible(el) {
                    if (!el) return false;
                    var rect = el.getBoundingClientRect();
                    if (rect.width < 10 || rect.height < 10) return false;
                    var st = getComputedStyle(el);
                    return st.display !== 'none' && st.visibility !== 'hidden' && st.opacity !== '0';
                }

                function findInput() {
                    var raw = queryAllDeep('textarea, [contenteditable], [role="textbox"], input:not([type="hidden"]):not([type="checkbox"]):not([type="radio"]):not([type="file"])');
                    var candidates = raw.filter(function(el) {
                        if (!isVisible(el)) return false;
                        if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') return true;
                        if (el.isContentEditable) return true;
                        return el.getAttribute('role') === 'textbox';
                    });
                    if (!candidates.length) return null;
                    // Privilégier le champ le plus bas (zone de chat)
                    candidates.sort(function(a, b) {
                        return b.getBoundingClientRect().bottom - a.getBoundingClientRect().bottom;
                    });
                    return candidates[0];
                }

                function setInputValue(el, text) {
                    el.focus();
                    if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') {
                        var proto = el.tagName === 'TEXTAREA'
                            ? window.HTMLTextAreaElement.prototype
                            : window.HTMLInputElement.prototype;
                        var setter = Object.getOwnPropertyDescriptor(proto, 'value')?.set;
                        if (setter) setter.call(el, text);
                        else el.value = text;
                        el.dispatchEvent(new Event('input', { bubbles: true }));
                        el.dispatchEvent(new Event('change', { bubbles: true }));
                    } else {
                        try {
                            document.execCommand('selectAll', false, null);
                            document.execCommand('insertText', false, text);
                        } catch(e) {
                            el.textContent = text;
                        }
                        el.dispatchEvent(new InputEvent('input', { bubbles: true, data: text, inputType: 'insertText' }));
                    }
                }

                function findSendButton(inputEl) {
                    var selectors = 'button[aria-label*="send" i], button[aria-label*="envoyer" i], button[data-testid*="send" i], button[type="submit"]';
                    var btns = queryAllDeep(selectors).filter(function(b) {
                        return isVisible(b) && !b.disabled && b.getAttribute('aria-disabled') !== 'true';
                    });
                    if (btns.length) return btns[btns.length - 1];

                    var parent = inputEl ? inputEl.closest('form, [role="region"], div') : null;
                    for (var step = 0; step < 4 && parent; step++) {
                        var localBtns = Array.from(parent.querySelectorAll('button')).filter(function(b) {
                            return isVisible(b) && !b.disabled && b.getAttribute('aria-disabled') !== 'true';
                        });
                        if (localBtns.length) return localBtns[localBtns.length - 1];
                        parent = parent.parentElement;
                    }
                    return null;
                }

                function extractSpeechText(node) {
                    if (!node) return '';
                    var clone = node.cloneNode(true);
                    clone.querySelectorAll('pre, code').forEach(function(codeEl) {
                        if ((codeEl.innerText || '').length > 50 || codeEl.tagName === 'PRE') {
                            codeEl.replaceWith(document.createTextNode(' (bloc de code) '));
                        }
                    });
                    return (clone.innerText || clone.textContent || '').replace(/\s+/g, ' ').trim();
                }

                function collectMessageNodes() {
                    var specific = queryAllDeep('[data-message-author-role="model"], [data-message-author-role="assistant"], [class*="assistant" i], [class*="model-response" i], [class*="response-content" i], [class*="markdown" i]')
                        .filter(isVisible);
                    if (specific.length) return specific;
                    return queryAllDeep('article, [role="article"], [class*="message" i]').filter(isVisible);
                }

                function isGenerating() {
                    var stops = queryAllDeep('button[aria-label*="stop" i], button[aria-label*="arrêter" i]').filter(isVisible);
                    return stops.length > 0;
                }

                var input = findInput();
                if (!input) {
                    if (window.AntigravityVoiceBridge) {
                        var taCount = queryAllDeep('textarea').length;
                        var ceCount = queryAllDeep('[contenteditable]').length;
                        var tbCount = queryAllDeep('[role="textbox"]').length;
                        var iframes = queryAllDeep('iframe').map(function(f) { return f.src || 'inline'; }).join(',');
                        window.AntigravityVoiceBridge.onBridgeLog(
                            'Input introuvable (ta=' + taCount + ', ce=' + ceCount + ', tb=' + tbCount +
                            ', iframes=[' + iframes + '], url=' + location.pathname + ')'
                        );
                    }
                    return 'NO_INPUT';
                }

                var initialNodes = collectMessageNodes();
                var baselineCount = initialNodes.length;
                var baselineLastText = baselineCount > 0 ? extractSpeechText(initialNodes[baselineCount - 1]) : '';

                if (window.AntigravityVoiceBridge) {
                    window.AntigravityVoiceBridge.onBridgeLog('Input OK: ' + input.tagName + ' id=' + (input.id || '-') + ' baseline=' + baselineCount);
                }

                setInputValue(input, prompt);

                setTimeout(function() {
                    var sendBtn = findSendButton(input);
                    if (sendBtn) {
                        if (window.AntigravityVoiceBridge) {
                            window.AntigravityVoiceBridge.onBridgeLog('Click Send: ' + (sendBtn.getAttribute('aria-label') || sendBtn.textContent || 'btn').trim());
                        }
                        sendBtn.click();
                    } else {
                        if (window.AntigravityVoiceBridge) {
                            window.AntigravityVoiceBridge.onBridgeLog('Pas de bouton Send -> Enter fallback');
                        }
                        input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                        input.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
                    }
                }, 90);

                if (window.__agVoiceWatcher) {
                    clearInterval(window.__agVoiceWatcher);
                }
                var lastCandidateText = '';
                var stableTicks = 0;
                var totalTicks = 0;
                var normPrompt = prompt.replace(/\s+/g, ' ').trim();

                window.__agVoiceWatcher = setInterval(function() {
                    totalTicks++;
                    if (totalTicks > 260) {
                        clearInterval(window.__agVoiceWatcher);
                        return;
                    }
                    var nodes = collectMessageNodes();
                    if (!nodes.length) return;

                    var candidate = '';
                    for (var i = nodes.length - 1; i >= 0; i--) {
                        var t = extractSpeechText(nodes[i]);
                        if (!t || t === normPrompt || t === baselineLastText) continue;
                        if (i >= baselineCount || t.length > baselineLastText.length + 3) {
                            candidate = t;
                            break;
                        }
                    }

                    if (!candidate) return;
                    if (candidate === lastCandidateText && !isGenerating()) {
                        stableTicks++;
                        if (stableTicks >= 3) {
                            clearInterval(window.__agVoiceWatcher);
                            if (window.AntigravityVoiceBridge) {
                                window.AntigravityVoiceBridge.onAssistantResponse(candidate);
                            }
                        }
                    } else {
                        lastCandidateText = candidate;
                        stableTicks = 0;
                    }
                }, 420);

                return 'OK';
            })();
        """.trimIndent()
    }
}
