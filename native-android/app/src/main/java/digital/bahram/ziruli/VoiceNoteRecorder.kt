package digital.bahram.ziruli

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

class VoiceNoteRecorder(context: Context) {
    private val appContext = context.applicationContext
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null

    fun start(): File {
        check(recorder == null) { "ضبط صدا از قبل شروع شده است." }
        val file = File(appContext.cacheDir, "ziruli_voice_${System.currentTimeMillis()}.m4a")
        val mediaRecorder = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(appContext) else MediaRecorder()
        try {
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC)
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mediaRecorder.setAudioEncodingBitRate(96000)
            mediaRecorder.setAudioSamplingRate(44100)
            mediaRecorder.setOutputFile(file.absolutePath)
            mediaRecorder.prepare()
            mediaRecorder.start()
            recorder = mediaRecorder
            outputFile = file
            return file
        } catch (error: Exception) {
            runCatching { mediaRecorder.release() }
            file.delete()
            throw error
        }
    }

    fun stop(): File {
        val active = recorder ?: throw IllegalStateException("ضبط صدا شروع نشده است.")
        val file = outputFile ?: throw IllegalStateException("فایل ضبط پیدا نشد.")
        try {
            active.stop()
        } catch (error: Exception) {
            file.delete()
            throw IllegalStateException("ضبط صدا کوتاه یا نامعتبر بود؛ دوباره تلاش کن.", error)
        } finally {
            active.release()
            recorder = null
            outputFile = null
        }
        check(file.exists() && file.length() > 0) { "فایل صوتی ساخته نشد." }
        return file
    }

    fun cancel() {
        val active = recorder
        val file = outputFile
        recorder = null
        outputFile = null
        if (active != null) {
            runCatching { active.stop() }
            active.release()
        }
        file?.delete()
    }
}
