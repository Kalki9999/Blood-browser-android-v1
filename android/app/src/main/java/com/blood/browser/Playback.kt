package com.blood.browser

import android.app.*
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.IBinder

class Playback : Service() {
    private lateinit var session: MediaSession
    private var player: MediaPlayer? = null
    override fun onBind(intent: Intent): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("media","Media playback", NotificationManager.IMPORTANCE_LOW))
        session = MediaSession(this,"Blood")
        session.setCallback(object : MediaSession.Callback() {
            override fun onPlay() { player?.start(); status(true) }
            override fun onPause() { player?.pause(); status(false) }
            override fun onStop() { stopSelf() }
        })
    }

    private fun status(playing: Boolean) {
        session.setPlaybackState(PlaybackState.Builder()
            .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_STOP)
            .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                player?.currentPosition?.toLong() ?: 0L, if (playing) 1f else 0f).build())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "stop") { stopSelf(); return START_NOT_STICKY }
        val stop = PendingIntent.getService(this,0,Intent(this, Playback::class.java).setAction("stop"),
            PendingIntent.FLAG_IMMUTABLE)
        startForeground(42,Notification.Builder(this,"media")
            .setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("Blood • Background audio")
            .setStyle(Notification.MediaStyle().setMediaSession(session.sessionToken))
            .addAction(Notification.Action.Builder(null as android.graphics.drawable.Icon?, "Stop",stop).build()).build())
        player?.release()
        player = MediaPlayer()
        runCatching {
            player!!.apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                setDataSource(Core.checked(intent?.dataString.orEmpty()))
                setOnCompletionListener { stopSelf() }
                setOnErrorListener { _,_,_ -> stopSelf(); true }
                setOnPreparedListener { it.start(); session.isActive = true; status(true) }
                prepareAsync()
            }
        }.onFailure { stopSelf() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        session.release()
        player?.release()
        super.onDestroy()
    }
}
