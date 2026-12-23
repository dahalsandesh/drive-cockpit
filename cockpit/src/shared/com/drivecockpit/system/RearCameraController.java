package com.drivecockpit.system;

import android.hardware.Camera;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.List;

/**
 * Manages live viewing of the head unit camera input safely without Reverse gear,
 * automatically yielding if physical Reverse gear engages.
 */
@SuppressWarnings("deprecation")
public class RearCameraController implements SurfaceHolder.Callback {
    public interface Listener {
        void onCameraState(String bannerText, boolean liveSignal);
    }

    private final HardwareBridge hw;
    private final Listener listener;
    private SurfaceHolder holder;
    private Camera camera;
    private boolean surfaceReady;
    private boolean desiredActive;
    private int currentChannel = 0;
    private boolean proMode = false;

    public RearCameraController(HardwareBridge hw, Listener listener) {
        this.hw = hw;
        this.listener = listener;
    }

    public void setProMode(boolean proMode) {
        this.proMode = proMode;
    }

    public void attachSurface(SurfaceView sv) {
        sv.getHolder().addCallback(this);
    }

    public int getChannel() {
        return currentChannel;
    }

    public void start(int channel) {
        this.currentChannel = channel;
        this.desiredActive = true;
        if (surfaceReady) openCameraInternal();
    }

    public void switchChannel(int channel) {
        this.currentChannel = channel;
        if (desiredActive && camera != null) {
            hw.setCameraChannel(channel);
            updateStatusBanner();
        } else {
            start(channel);
        }
    }

    public void stop() {
        desiredActive = false;
        releaseCameraInternal();
    }

    public void updateStatusBanner() {
        if (listener == null || !desiredActive) return;
        String st = hw.getSysProp("sys.camera.status", "-1");
        if (!proMode) {
            if ("1".equals(st)) {
                listener.onCameraState("Rear Camera Active", true);
            } else if ("0".equals(st)) {
                listener.onCameraState("Waiting for Camera Video Signal", false);
            } else {
                listener.onCameraState("Opening Camera...", false);
            }
            return;
        }
        String chName = (currentChannel == 0) ? "REAR CAM (CH 0)" :
                (currentChannel == 1 ? "FRONT / ASSIST (CH 1)" : "AUX VIDEO (CH 2)");
        if ("1".equals(st)) {
            listener.onCameraState(chName + "  •  LIVE SIGNAL", true);
        } else if ("0".equals(st)) {
            listener.onCameraState(chName + "  •  OPEN (Awaiting +12V camera power / video sync)", false);
        } else {
            listener.onCameraState(chName + "  •  Initializing MUX (" + st + ")", false);
        }
    }

    private void openCameraInternal() {
        releaseCameraInternal();
        if (!desiredActive || holder == null) return;
        if (hw.getBackCarStatus()) {
            if (listener != null) listener.onCameraState("Reverse Gear Active", true);
            return;
        }
        try {
            hw.setCameraChannel(currentChannel);
            hw.setBackCarCameraEnable(true);
            camera = Camera.open(0);
            Camera.Parameters params = camera.getParameters();
            List<Camera.Size> sizes = params.getSupportedPreviewSizes();
            if (sizes != null) {
                Camera.Size best = null;
                for (Camera.Size s : sizes) {
                    if ((s.width == 1280 && s.height == 720) || (s.width == 1920 && s.height == 1080)) {
                        best = s;
                        if (s.width == 1280) break;
                    }
                }
                if (best != null) {
                    params.setPreviewSize(best.width, best.height);
                    camera.setParameters(params);
                }
            }
            camera.setPreviewDisplay(holder);
            camera.startPreview();
            updateStatusBanner();
        } catch (Throwable t) {
            releaseCameraInternal();
            if (listener != null) {
                listener.onCameraState(proMode ? ("Camera busy: " + t.getMessage()) : "Camera Unavailable", false);
            }
        }
    }

    private void releaseCameraInternal() {
        if (camera != null) {
            try { camera.stopPreview(); } catch (Throwable ignored) {}
            try { camera.release(); } catch (Throwable ignored) {}
            camera = null;
        }
        hw.setBackCarCameraEnable(false);
        hw.setCameraChannel(3);
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        this.holder = holder;
        this.surfaceReady = true;
        if (desiredActive) openCameraInternal();
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        this.holder = holder;
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        this.surfaceReady = false;
        releaseCameraInternal();
    }
}
