package com.alandalus.ashraf

import android.os.Bundle
import com.getcapacitor.BridgeActivity
import com.alandalus.ashraf.player.AudioPlayerPlugin
import com.alandalus.ashraf.player.DownloaderPlugin

class MainActivity : BridgeActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        registerPlugin(AudioPlayerPlugin::class.java)
        registerPlugin(DownloaderPlugin::class.java)
        super.onCreate(savedInstanceState)
    }
}
