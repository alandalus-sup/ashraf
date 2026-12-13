package com.alandalus.ashraf;

import android.os.Bundle;
import com.getcapacitor.BridgeActivity;
import com.alandalus.ashraf.player.AudioPlayerPlugin;

public class MainActivity extends BridgeActivity {
    @Override
    public void onCreate(Bundle savedInstanceState) {
        registerPlugin(AudioPlayerPlugin.class);
        super.onCreate(savedInstanceState);
    }
}
