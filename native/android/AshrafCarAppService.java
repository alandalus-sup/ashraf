package com.alandalus.ashraf.player;

import androidx.car.app.CarAppService;
import androidx.car.app.Session;
import androidx.car.app.SessionInfo;
import androidx.car.app.validation.HostValidator;

/**
 * The templated media entry point: this is what gives the app its own screens
 * inside Android Auto instead of the small media card the browser service alone
 * produces. It is a thin shell - the audio, the session and the notification
 * still belong to AudioPlayerService.
 */
public class AshrafCarAppService extends CarAppService {

    @Override
    public HostValidator createHostValidator() {
        /* the app is installed outside Play, so any car host has to be accepted */
        return HostValidator.ALLOW_ALL_HOSTS_VALIDATOR;
    }

    @Override
    public Session onCreateSession(SessionInfo sessionInfo) {
        return new AshrafCarSession();
    }
}
