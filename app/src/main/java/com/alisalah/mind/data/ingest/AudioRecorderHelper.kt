package com.alisalah.mind.data.ingest

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.util.UUID

class AudioRecorderHelper(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    fun start(): Result<File> = runCatching {
        stopSilently()
        val outFile = File(FileIngestHelper.vaultDir(context), "rec_${UUID.randomUUID().toString().take(8)}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        mr.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64_000)
            setAudioSamplingRate(16_000)
            setOutputFile(outFile.absolutePath)
            prepare()
            start()
        }
        recorder = mr
        currentFile = outFile
        outFile
    }

    fun stopAndGetFile(): File? {
        val file = currentFile
        runCatching {
            recorder?.stop()
        }.onFailure {
            file?.delete()
            recorder?.release()
            recorder = null
            currentFile = null
            return null
        }
        runCatching { recorder?.release() }
        recorder = null
        currentFile = null
        return file?.takeIf { it.exists() && it.length() > 0L }
    }

    fun cancel() {
        val file = currentFile
        stopSilently()
        file?.delete()
    }

    private fun stopSilently() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        currentFile = null
    }
}
