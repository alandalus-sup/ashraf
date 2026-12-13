package com.alandalus.ashraf;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;
import com.alandalus.ashraf.player.AudioPlayerPlugin;
import com.alandalus.ashraf.player.DownloaderPlugin;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(AudioPlayerPlugin.class);
        registerPlugin(DownloaderPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
