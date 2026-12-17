package com.makerspace.robotlab.intro

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.audio.AudioPlayerController
import com.pico.spatial.core.ecs.resource.AudioResource

/**
 * Original procedurally synthesised mechanical sound effects stored under assets/sounds.
 * Primary path: PICO Spatial SDK AudioResource attached to the moving Go2 wrapper entity,
 * giving position-following spatialisation (far -> near). If the spatial audio module is
 * unavailable on the current device/emulator, it degrades to Android SoundPool and, if
 * that also fails, silently disables audio. Sound must never block the intro.
 */
class IntroAudioController(
    private val context: Context,
    private val entityProvider: () -> Entity?,
) {
    private enum class Mode { UNINIT, SPATIAL, FALLBACK, DISABLED }

    private var mode = Mode.UNINIT
    private var muted = false

    private val spatialResources = HashMap<String, AudioResource>()
    private val spatialPlayers = ArrayList<AudioPlayerController>()
    private var servoLoopPlayer: AudioPlayerController? = null

    private var soundPool: SoundPool? = null
    private val fallbackIds = HashMap<String, Int>()
    private var fallbackServoStream: Int = 0
    private var fallbackServoPlaying = false

    fun setMuted(value: Boolean) {
        muted = value
        Log.i(TAG, "muted=$value")
        if (value) stopServo()
    }

    private fun ensureMode() {
        if (mode != Mode.UNINIT) return
        mode = try {
            // Probe one resource on the spatial path.
            loadSpatial("boot", "sounds/intro_boot.wav")
            Log.i(TAG, "PICO spatial audio ready (ObjectAudio attached to Go2 wrapper)")
            Mode.SPATIAL
        } catch (t: Throwable) {
            Log.w(TAG, "spatial audio unavailable, trying SoundPool fallback: ${t.message}")
            try {
                initFallback()
                Mode.FALLBACK
            } catch (t2: Throwable) {
                Log.w(TAG, "audio disabled: ${t2.message}")
                Mode.DISABLED
            }
        }
    }

    private fun loadSpatial(key: String, path: String): AudioResource {
        spatialResources[key]?.let { return it }
        val assetUri = if (path.startsWith("asset://")) path else "asset://$path"
        val res = AudioResource.load(key, assetUri, LoadType.FROM_ASSETS)
        spatialResources[key] = res
        return res
    }

    private fun initFallback() {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val pool = SoundPool.Builder().setMaxStreams(6).setAudioAttributes(attrs).build()
        soundPool = pool
        val names = mapOf(
            "boot" to "intro_boot.wav",
            "step_a" to "intro_step_a.wav",
            "step_b" to "intro_step_b.wav",
            "servo" to "intro_servo_loop.wav",
            "confirm" to "intro_confirm.wav",
            "chime" to "intro_brand_chime.wav",
            "greet" to "intro_greet.wav",
        )
        for ((key, file) in names) {
            try {
                context.assets.openFd("sounds/$file").use { afd ->
                    val id = pool.load(afd, 1)
                    if (id != 0) fallbackIds[key] = id
                }
            } catch (t: Throwable) {
                Log.w(TAG, "fallback load failed for $key: ${t.message}")
            }
        }
        Log.i(TAG, "SoundPool fallback initialised, loaded=${fallbackIds.size}")
    }

    private fun playSpatial(key: String, path: String, volume: Float): AudioPlayerController? {
        val entity = entityProvider() ?: return null
        val res = loadSpatial(key, path)
        val controller = entity.playAudio(res)
        controller.setVolume(volume.coerceIn(0f, 1f))
        controller.play()
        spatialPlayers.add(controller)
        // Keep the live controller list bounded.
        while (spatialPlayers.size > 12) {
            val old = spatialPlayers.removeAt(0)
            try {
                old.stop()
                old.close()
            } catch (_: Throwable) {
            }
        }
        return controller
    }

    private fun playFallback(key: String, volume: Float, loop: Boolean = false): Int {
        val pool = soundPool ?: return 0
        val id = fallbackIds[key] ?: return 0
        return pool.play(id, volume.coerceIn(0f, 1f), volume.coerceIn(0f, 1f), 1, if (loop) -1 else 0, 1f)
    }

    private fun play(key: String, path: String, volume: Float) {
        if (muted) return
        ensureMode()
        try {
            when (mode) {
                Mode.SPATIAL -> playSpatial(key, path, volume)
                Mode.FALLBACK -> playFallback(key, volume)
                else -> {}
            }
        } catch (t: Throwable) {
            Log.w(TAG, "play $key failed: ${t.message}")
        }
    }

    fun playBoot() = play("boot", "sounds/intro_boot.wav", IntroConfig.BOOT_VOLUME_DEFAULT)

    fun playStep(indexParity: Int) {
        if (indexParity % 2 == 0) {
            play("step_a", "sounds/intro_step_a.wav", IntroConfig.STEP_VOLUME_DEFAULT)
        } else {
            play("step_b", "sounds/intro_step_b.wav", IntroConfig.STEP_VOLUME_DEFAULT)
        }
    }

    fun playConfirm() = play("confirm", "sounds/intro_confirm.wav", IntroConfig.CONFIRM_VOLUME_DEFAULT)

    fun playBrandChime() = play("chime", "sounds/intro_brand_chime.wav", IntroConfig.CHIME_VOLUME_DEFAULT)

    fun playGreet() = play("greet", "sounds/intro_greet.wav", IntroConfig.GREET_VOLUME_DEFAULT)

    /** Start the low-volume servo loop while the robot is running toward the user. */
    fun startServo(volume: Float = IntroConfig.SERVO_VOLUME_DEFAULT) {
        if (muted) return
        ensureMode()
        try {
            when (mode) {
                Mode.SPATIAL -> {
                    val entity = entityProvider() ?: return
                    if (servoLoopPlayer == null) {
                        val res = loadSpatial("servo", "sounds/intro_servo_loop.wav")
                        val controller = entity.playAudio(res)
                        controller.setLoop(true)
                        controller.setVolume(volume.coerceIn(0f, 1f))
                        servoLoopPlayer = controller
                    }
                    servoLoopPlayer?.setVolume(volume.coerceIn(0f, 1f))
                    servoLoopPlayer?.play()
                }
                Mode.FALLBACK -> {
                    if (!fallbackServoPlaying) {
                        fallbackServoStream = playFallback("servo", volume, loop = true)
                        fallbackServoPlaying = fallbackServoStream != 0
                    } else if (fallbackServoStream != 0) {
                        soundPool?.setVolume(fallbackServoStream, volume, volume)
                    }
                }
                else -> {}
            }
        } catch (t: Throwable) {
            Log.w(TAG, "servo start failed: ${t.message}")
        }
    }

    fun stopServo() {
        try {
            servoLoopPlayer?.stop()
        } catch (_: Throwable) {
        }
        if (fallbackServoPlaying && fallbackServoStream != 0) {
            try {
                soundPool?.stop(fallbackServoStream)
            } catch (_: Throwable) {
            }
        }
        fallbackServoPlaying = false
        fallbackServoStream = 0
    }

    /** Stop one-shot sounds and release spatial resources when leaving the intro. */
    fun release() {
        stopServo()
        for (p in spatialPlayers) {
            try {
                p.stop()
                p.close()
            } catch (_: Throwable) {
            }
        }
        spatialPlayers.clear()
        try {
            servoLoopPlayer?.stop()
            servoLoopPlayer?.close()
        } catch (_: Throwable) {
        }
        servoLoopPlayer = null
        for (r in spatialResources.values) {
            try {
                r.close()
            } catch (_: Throwable) {
            }
        }
        spatialResources.clear()
        try {
            soundPool?.release()
        } catch (_: Throwable) {
        }
        soundPool = null
        fallbackIds.clear()
        mode = Mode.UNINIT
    }

    companion object {
        private const val TAG = "PlayCADIntroAudio"
    }
}
