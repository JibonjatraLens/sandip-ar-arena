package com.sandip.arena;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.graphics.Color;
import com.google.ar.core.*;
import com.google.ar.core.exceptions.*;
import java.nio.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class MainActivity extends Activity implements GLSurfaceView.Renderer {
    private GLSurfaceView view;
    private TextView status;
    private Session session;
    private boolean installRequested = false;
    private boolean active = false;
    private boolean textureConfigured = false;
    private boolean planeDetected = false;
    private int surfaceWidth = 0, surfaceHeight = 0, displayRotation = -1;
    private int texture = -1, program, pos, uv, sampler;
    private FloatBuffer vertices, coords;
    private final float[] positions = {-1,-1,1,-1,-1,1,1,1};
    private final float[] transformed = new float[8];

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        view = new GLSurfaceView(this);
        view.setEGLContextClientVersion(2);
        view.setRenderer(this);
        view.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        root.addView(view);
        status = new TextView(this);
        status.setText("SANDIP AR ARENA\nStarting AR camera...");
        status.setTextColor(Color.WHITE);
        status.setTextSize(18);
        status.setGravity(Gravity.CENTER);
        status.setBackgroundColor(0x99000000);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        root.addView(status, p);
        setContentView(root);
    }

    private void startAR() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.CAMERA}, 1);
            return;
        }
        try {
            ArCoreApk.InstallStatus result =
                ArCoreApk.getInstance().requestInstall(this, !installRequested);
            if (result == ArCoreApk.InstallStatus.INSTALL_REQUESTED) {
                installRequested = true;
                return;
            }
            if (session == null) {
                session = new Session(this);
                Config config = new Config(session);
                config.setUpdateMode(Config.UpdateMode.LATEST_CAMERA_IMAGE);
                config.setPlaneFindingMode(Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL);
                session.configure(config);
            }
            session.resume();
            active = true;
            view.onResume();
            status.setText("SANDIP AR ARENA\nAR CAMERA ACTIVE");
        } catch (UnavailableException | SecurityException e) {
            status.setText("ARCore unavailable: " + e.getMessage());
        } catch (CameraNotAvailableException e) {
            status.setText("Camera unavailable. Reopen the app.");
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (view != null) view.onResume();
        startAR();
    }

    @Override protected void onPause() {
        super.onPause();
        if (active && session != null) {
            session.pause();
            active = false;
        }
        if (view != null) view.onPause();
    }

    @Override public void onRequestPermissionsResult(int r, String[] p, int[] g) {
        super.onRequestPermissionsResult(r, p, g);
        if (r == 1 && g.length > 0 && g[0] == PackageManager.PERMISSION_GRANTED) {
            startAR();
        } else {
            status.setText("Camera permission required.");
        }
    }

    @Override public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        int[] id = new int[1];
        GLES20.glGenTextures(1, id, 0);
        texture = id[0];
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR);
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR);
        String vs = "attribute vec4 a; attribute vec2 b; varying vec2 c; void main(){gl_Position=a;c=b;}";
        String fs = "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 c; uniform samplerExternalOES s; void main(){gl_FragColor=texture2D(s,c);}";
        program = link(vs, fs);
        pos = GLES20.glGetAttribLocation(program, "a");
        uv = GLES20.glGetAttribLocation(program, "b");
        sampler = GLES20.glGetUniformLocation(program, "s");
        vertices = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
        vertices.put(positions).position(0);
        coords = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer();
    }

    @Override public void onSurfaceChanged(GL10 gl, int w, int h) {
        GLES20.glViewport(0, 0, w, h);
        surfaceWidth = w;
        surfaceHeight = h;
        displayRotation = -1;
    }

    @Override public void onDrawFrame(GL10 gl) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT | GLES20.GL_DEPTH_BUFFER_BIT);
        if (session == null || !active || program == 0) return;
        try {
            if (!textureConfigured) { session.setCameraTextureNames(new int[]{texture}); textureConfigured = true; }
            int rotation = getWindowManager().getDefaultDisplay().getRotation();
            if (surfaceWidth > 0 && surfaceHeight > 0 && rotation != displayRotation) {
                session.setDisplayGeometry(rotation, surfaceWidth, surfaceHeight);
                displayRotation = rotation;
            }
            Frame frame = session.update();
            boolean foundPlane = false;
            for (Plane plane : frame.getUpdatedTrackables(Plane.class)) {
                if (plane.getTrackingState() == TrackingState.TRACKING) {
                    foundPlane = true;
                    break;
                }
            }
            if (foundPlane != planeDetected) {
                planeDetected = foundPlane;
                runOnUiThread(() -> status.setText(
                    planeDetected
                        ? "SANDIP AR ARENA\\nSURFACE DETECTED"
                        : "SANDIP AR ARENA\\nSEARCHING FOR SURFACE..."
                ));
            }
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, positions,
                Coordinates2d.TEXTURE_NORMALIZED, transformed);
            coords.clear();
            coords.put(transformed).position(0);
            GLES20.glUseProgram(program);
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texture);
            GLES20.glUniform1i(sampler, 0);
            vertices.position(0);
            GLES20.glEnableVertexAttribArray(pos);
            GLES20.glVertexAttribPointer(pos, 2, GLES20.GL_FLOAT, false, 0, vertices);
            coords.position(0);
            GLES20.glEnableVertexAttribArray(uv);
            GLES20.glVertexAttribPointer(uv, 2, GLES20.GL_FLOAT, false, 0, coords);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
            GLES20.glDisableVertexAttribArray(pos);
            GLES20.glDisableVertexAttribArray(uv);
        } catch (CameraNotAvailableException | IllegalStateException e) {
            runOnUiThread(() -> status.setText("AR camera paused. Reopen app."));
        }
    }

    private int link(String v, String f) {
        int a = shader(GLES20.GL_VERTEX_SHADER, v);
        int b = shader(GLES20.GL_FRAGMENT_SHADER, f);
        int p = GLES20.glCreateProgram();
        GLES20.glAttachShader(p, a);
        GLES20.glAttachShader(p, b);
        GLES20.glLinkProgram(p);
        int[] ok = new int[1];
        GLES20.glGetProgramiv(p, GLES20.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException(GLES20.glGetProgramInfoLog(p));
        return p;
    }

    private int shader(int type, String source) {
        int s = GLES20.glCreateShader(type);
        GLES20.glShaderSource(s, source);
        GLES20.glCompileShader(s);
        int[] ok = new int[1];
        GLES20.glGetShaderiv(s, GLES20.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) throw new RuntimeException(GLES20.glGetShaderInfoLog(s));
        return s;
    }

    @Override protected void onDestroy() {
        if (session != null) session.close();
        super.onDestroy();
    }
}
