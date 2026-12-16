package com.duoparlo.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

class AudioRecordCaptureEngine {

    private val capturing = AtomicBoolean(false)
    private val sampleBuffer = ShortArray(CHUNK_SIZE_SHORTS)

    @Volatile
    private var activeRecord: AudioRecord? = null

    @Volatile
    private var captureJob: Job? = null

    fun isCapturing(): Boolean = capturing.get()

    @SuppressLint("MissingPermission")
    fun start(
        scope: CoroutineScope,
        onAudioChunk: (ShortArray, Int, Float) -> Unit,
        onFinished: (() -> Unit)? = null,
    ): Boolean {
        if (capturing.get()) {
            return true
        }

        val record = try {
            createInitializedAudioRecord()
        } catch (se: SecurityException) {
            Log.w(TAG, "Microphone permission missing or revoked when creating AudioRecord", se)
            return false
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to create AudioRecord", t)
            return false
        }

        if (record == null) {
            Log.e(TAG, "Unable to initialize AudioRecord with MIC or VOICE_RECOGNITION")
            return false
        }

        try {
            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                Log.e(TAG, "AudioRecord did not enter RECORDSTATE_RECORDING")
                safeRelease(record)
                return false
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "Microphone permission revoked on startRecording()", se)
            safeRelease(record)
            return false
        } catch (ise: IllegalStateException) {
            Log.e(TAG, "AudioRecord startRecording() failed", ise)
            safeRelease(record)
            return false
        }

        activeRecord = record
        capturing.set(true)

        captureJob = scope.launch(Dispatchers.IO) {
            try {
                while (isActive && capturing.get()) {
                    val readCount = try {
                        record.read(sampleBuffer, 0, sampleBuffer.size)
                    } catch (se: SecurityException) {
                        Log.w(TAG, "Microphone permission revoked while reading audio", se)
                        break
                    } catch (ise: IllegalStateException) {
                        Log.w(TAG, "AudioRecord read interrupted", ise)
                        break
                    }

                    if (readCount > 0) {
                        val rms = AudioPreprocessor.computeRms(sampleBuffer, readCount)
                        val level = AudioPreprocessor.rmsToMeterLevel(rms)
                        onAudioChunk(sampleBuffer, readCount, level)
                    } else if (readCount < 0) {
                        if (readCount == AudioRecord.ERROR_DEAD_OBJECT) {
                            Log.w(TAG, "AudioRecord encountered ERROR_DEAD_OBJECT")
                        }
                        break
                    }
                }
            } finally {
                capturing.set(false)
                activeRecord = null
                safeStop(record)
                safeRelease(record)
                onFinished?.invoke()
            }
        }

        return true
    }

    suspend fun stop() {
        capturing.set(false)
        activeRecord?.let { safeStop(it) }
        val job = captureJob
        captureJob = null
        job?.join()
    }

    fun cancel() {
        capturing.set(false)
        activeRecord?.let { safeStop(it) }
        captureJob?.cancel()
        captureJob = null
    }

    @SuppressLint("MissingPermission")
    private fun createInitializedAudioRecord(): AudioRecord? {
        val minBytes = AudioRecord.getMinBufferSize(SAMPLE_RATE_HZ, CHANNEL_CONFIG, AUDIO_FORMAT)
        val minChunkBytes = CHUNK_SIZE_SHORTS * 2 * 2
        val bufferSizeBytes = if (minBytes <= 0) {
            CHUNK_SIZE_SHORTS * 2 * 4
        } else {
            maxOf(minBytes * 2, minChunkBytes)
        }

        // Prefer MIC first to avoid overly aggressive vendor VOICE_RECOGNITION attenuation
        val sources = intArrayOf(
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
        )

        for (source in sources) {
            var candidate: AudioRecord? = null
            try {
                candidate = AudioRecord(
                    source,
                    SAMPLE_RATE_HZ,
                    CHANNEL_CONFIG,
                    AUDIO_FORMAT,
                    bufferSizeBytes,
                )
                if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                    return candidate
                }
                safeRelease(candidate)
            } catch (se: SecurityException) {
                candidate?.let { safeRelease(it) }
                throw se
            } catch (t: Throwable) {
                Log.w(TAG, "AudioSource $source failed to initialize", t)
                candidate?.let { safeRelease(it) }
            }
        }
        return null
    }

    private fun safeStop(record: AudioRecord) {
        try {
            if (record.state == AudioRecord.STATE_INITIALIZED &&
                record.recordingState == AudioRecord.RECORDSTATE_RECORDING
            ) {
                record.stop()
            }
        } catch (_: Throwable) {
        }
    }

    private fun safeRelease(record: AudioRecord) {
        try {
            record.release()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TAG = "AudioRecordCapture"
        const val SAMPLE_RATE_HZ = 16_000
        const val CHANNEL_CONFIG = AudioFormat.CHANNEL_IN_MONO
        const val AUDIO_FORMAT = AudioFormat.ENCODING_PCM_16BIT
        const val CHUNK_SIZE_SHORTS = 2048
    }
}
