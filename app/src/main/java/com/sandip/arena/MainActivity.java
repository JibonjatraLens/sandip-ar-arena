package com.sandip.arena;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.opengl.GLES11Ext;
import android.opengl.GLES20;
import android.opengl.Matrix;
import android.view.MotionEvent;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;
import java.net.NetworkInterface;
import java.net.Inet4Address;
import java.util.Enumeration;
import java.util.Random;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import android.graphics.Color;
import com.google.ar.core.*;
import com.google.ar.core.exceptions.*;
import java.nio.*;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class MainActivity extends Activity implements GLSurfaceView.Renderer {
    private GLSurfaceView view;
    private TextView status;
    private LocalRoom localRoom;
    private EditText hostIpInput, roomCodeInput, playerNameInput;
    private volatile String playerName = "Player";
    private final Map<String, Integer> playerScores = new LinkedHashMap<>();
    private Session session;
    private boolean installRequested = false;
    private boolean active = false;
    private boolean textureConfigured = false;
    private boolean planeDetected = false;
    private volatile boolean tapPending = false;
    private volatile boolean resetPending = false;
    private volatile float tapX, tapY;
    private final List<Anchor> placedAnchors = new ArrayList<>();
    private int playerScore = 0;
    private int cubeProgram, cubePos, cubeMvp;
    private FloatBuffer cubeBuffer;
    private final float[] projection = new float[16];
    private final float[] cameraView = new float[16];
    private final float[] model = new float[16];
    private final float[] viewModel = new float[16];
    private final float[] mvp = new float[16];
    private int surfaceWidth = 0, surfaceHeight = 0, displayRotation = -1;
    private int texture = -1, program, pos, uv, sampler;
    private FloatBuffer vertices, coords;
    private final float[] positions = {-1,-1,1,-1,-1,1,1,1};
    private final float[] transformed = new float[8];

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout root = new FrameLayout(this);
        view = new GLSurfaceView(this);
        view.setEGLContextClientVersion(2);
        view.setRenderer(this);
        view.setRenderMode(GLSurfaceView.RENDERMODE_CONTINUOUSLY);
        root.addView(view);
        view.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_UP) {
                tapX = event.getX();
                tapY = event.getY();
                tapPending = true;
            }
            return true;
        });
        status = new TextView(this);
        status.setText("SANDIP AR ARENA\nStarting AR camera...");
        status.setTextColor(Color.WHITE);
        status.setTextSize(18);
        status.setGravity(Gravity.CENTER);
        status.setBackgroundColor(0x99000000);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        root.addView(status, p);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(16, 12, 16, 12);
        panel.setBackgroundColor(0xCC101820);

        playerNameInput = new EditText(this);
        playerNameInput.setSingleLine(true);
        playerNameInput.setHint("Your Player Name");
        playerNameInput.setText("Player");
        playerNameInput.setTextColor(Color.WHITE);
        panel.addView(playerNameInput);

        Button hostButton = new Button(this);
        hostButton.setText("CREATE WIFI ROOM");
        panel.addView(hostButton);

        hostIpInput = new EditText(this);
        hostIpInput.setSingleLine(true);
        hostIpInput.setHint("Host IP address");
        hostIpInput.setTextColor(Color.WHITE);
        panel.addView(hostIpInput);

        roomCodeInput = new EditText(this);
        roomCodeInput.setSingleLine(true);
        roomCodeInput.setHint("6 digit Room Code");
        roomCodeInput.setTextColor(Color.WHITE);
        panel.addView(roomCodeInput);

        Button joinButton = new Button(this);
        joinButton.setText("JOIN WIFI ROOM");
        panel.addView(joinButton);
        Button resetButton = new Button(this);
        resetButton.setText("RESET GAME");
        panel.addView(resetButton);
        resetButton.setOnClickListener(v -> resetPending = true);

        FrameLayout.LayoutParams panelParams =
            new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        root.addView(panel, panelParams);

        localRoom = new LocalRoom(new LocalRoom.Listener() {
            @Override public void onMessage(String message) {
                runOnUiThread(() -> {
                    if (message.startsWith("RESET|")) {
                        for (Anchor anchor : placedAnchors) anchor.detach();
                        placedAnchors.clear();
                        playerScore = 0;
                        for (String name : playerScores.keySet()) {
                            playerScores.put(name, 0);
                        }
                        updateScoreboard();
                    } else if (message.startsWith("HELLO|")) {
                        String name = message.substring(6).trim();
                        if (!name.isEmpty()) {
                            playerScores.putIfAbsent(name, 0);
                            updateScoreboard();
                            for (Map.Entry<String, Integer> entry : playerScores.entrySet()) {
                                if (localRoom != null) {
                                    localRoom.send("SCORE|" + entry.getKey() + "|" + entry.getValue());
                                }
                            }
                        }
                    } else if (message.startsWith("LEAVE|")) {
                        String name = message.substring(6).trim();
                        playerScores.remove(name);
                        updateScoreboard();
                    } else if (message.startsWith("SCORE|")) {
                        String[] parts = message.split("\\|", 3);
                        if (parts.length == 3) {
                            try {
                                playerScores.put(parts[1], Integer.parseInt(parts[2]));
                                updateScoreboard();
                            } catch (NumberFormatException ignored) {}
                        }
                    } else {
                        status.setText("SANDIP AR ARENA\n" + message);
                    }
                });
            }
            @Override public void onStatus(String message) {
                runOnUiThread(() -> status.setText("SANDIP AR ARENA\n" + message));
            }
        });

        hostButton.setOnClickListener(v -> {
            playerName = playerNameInput.getText().toString().trim().replace("|", "");
            if (playerName.isEmpty()) playerName = "Player";
            playerScores.put(playerName, playerScore);
            String code = String.format("%06d", new Random().nextInt(1000000));
            roomCodeInput.setText(code);
            String ip = getLocalIp();
            hostIpInput.setText(ip);
            localRoom.host(code);
            status.setText("ROOM CODE: " + code + "\nHOST IP: " + ip);
        });

        joinButton.setOnClickListener(v -> {
            playerName = playerNameInput.getText().toString().trim().replace("|", "");
            if (playerName.isEmpty()) playerName = "Player";
            playerScores.put(playerName, playerScore);
            String ip = hostIpInput.getText().toString().trim();
            String code = roomCodeInput.getText().toString().trim();
            if (ip.isEmpty() || code.length() != 6) {
                Toast.makeText(this, "Enter Host IP and 6 digit code", Toast.LENGTH_SHORT).show();
                return;
            }
            localRoom.join(ip, code, playerName);
        });

        setContentView(root);
    }

    private void updateScoreboard() {
        StringBuilder board = new StringBuilder("SANDIP AR ARENA\nSCOREBOARD\n");
        for (Map.Entry<String, Integer> entry : playerScores.entrySet()) {
            board.append(entry.getKey()).append(": ")
                 .append(entry.getValue()).append("\n");
        }
        status.setText(board.toString());
    }

    private String getLocalIp() {
        try {
            String fallback = null;
            Enumeration<NetworkInterface> interfaces =
                NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                boolean wifi = ni.getName().startsWith("wlan")
                    || ni.getName().startsWith("ap")
                    || ni.getName().startsWith("swlan");
                Enumeration<java.net.InetAddress> addresses =
                    ni.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    java.net.InetAddress address = addresses.nextElement();
                    if (!address.isLoopbackAddress()
                        && address instanceof Inet4Address) {
                        String ip = address.getHostAddress();
                        if (wifi) return ip;
                        if (fallback == null) fallback = ip;
                    }
                }
            }
            return fallback != null ? fallback : "Check Wi-Fi IP in phone settings";
        } catch (Exception ignored) {
            return "Check Wi-Fi IP in phone settings";
        }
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

        String cubeVs = "attribute vec4 a; uniform mat4 m; void main(){gl_Position=m*a;}";
        String cubeFs = "precision mediump float; void main(){gl_FragColor=vec4(0.1,0.9,0.3,1.0);}";
        cubeProgram = link(cubeVs, cubeFs);
        cubePos = GLES20.glGetAttribLocation(cubeProgram, "a");
        cubeMvp = GLES20.glGetUniformLocation(cubeProgram, "m");

        float[] cube = {
            -0.05f,-0.05f,-0.05f, 0.05f,-0.05f,-0.05f, 0.05f,0.05f,-0.05f,
            -0.05f,-0.05f,-0.05f, 0.05f,0.05f,-0.05f, -0.05f,0.05f,-0.05f,
            -0.05f,-0.05f,0.05f, 0.05f,0.05f,0.05f, 0.05f,-0.05f,0.05f,
            -0.05f,-0.05f,0.05f, -0.05f,0.05f,0.05f, 0.05f,0.05f,0.05f,
            -0.05f,-0.05f,-0.05f, -0.05f,0.05f,-0.05f, -0.05f,0.05f,0.05f,
            -0.05f,-0.05f,-0.05f, -0.05f,0.05f,0.05f, -0.05f,-0.05f,0.05f,
            0.05f,-0.05f,-0.05f, 0.05f,-0.05f,0.05f, 0.05f,0.05f,0.05f,
            0.05f,-0.05f,-0.05f, 0.05f,0.05f,0.05f, 0.05f,0.05f,-0.05f,
            -0.05f,-0.05f,-0.05f, -0.05f,-0.05f,0.05f, 0.05f,-0.05f,0.05f,
            -0.05f,-0.05f,-0.05f, 0.05f,-0.05f,0.05f, 0.05f,-0.05f,-0.05f,
            -0.05f,0.05f,-0.05f, 0.05f,0.05f,0.05f, -0.05f,0.05f,0.05f,
            -0.05f,0.05f,-0.05f, 0.05f,0.05f,-0.05f, 0.05f,0.05f,0.05f
        };
        cubeBuffer = ByteBuffer.allocateDirect(cube.length * 4)
            .order(ByteOrder.nativeOrder()).asFloatBuffer();
        cubeBuffer.put(cube).position(0);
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
            if (resetPending) {
                resetPending = false;
                for (Anchor anchor : placedAnchors) anchor.detach();
                placedAnchors.clear();
                playerScore = 0;
                runOnUiThread(() -> {
                    playerScores.put(playerName, 0);
                    updateScoreboard();
                });
                if (localRoom != null) localRoom.send("RESET|" + playerName);
            }
            boolean foundPlane = false;
            for (Plane plane : frame.getUpdatedTrackables(Plane.class)) {
                if (plane.getTrackingState() == TrackingState.TRACKING) {
                    foundPlane = true;
                    break;
                }
            }
            if (foundPlane != planeDetected) {
                planeDetected = foundPlane;
                runOnUiThread(() -> updateScoreboard());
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

            if (tapPending) {
                tapPending = false;
                for (HitResult hit : frame.hitTest(tapX, tapY)) {
                    Trackable trackable = hit.getTrackable();
                    if (trackable instanceof Plane
                        && trackable.getTrackingState() == TrackingState.TRACKING
                        && ((Plane) trackable).isPoseInPolygon(hit.getHitPose())) {
                        if (placedAnchors.size() >= 30) {
                            placedAnchors.remove(0).detach();
                        }
                        placedAnchors.add(hit.createAnchor());
                        playerScore++;
                        runOnUiThread(() -> {
                            playerScores.put(playerName, playerScore);
                            updateScoreboard();
                            view.performHapticFeedback(
                                android.view.HapticFeedbackConstants.CONFIRM
                            );
                        });
                        if (localRoom != null) {
                            localRoom.send("SCORE|" + playerName + "|" + playerScore);
                        }
                        break;
                    }
                }
            }

            Camera camera = frame.getCamera();
            camera.getProjectionMatrix(projection, 0, 0.1f, 100f);
            camera.getViewMatrix(cameraView, 0);
            GLES20.glEnable(GLES20.GL_DEPTH_TEST);
            GLES20.glUseProgram(cubeProgram);
            GLES20.glEnableVertexAttribArray(cubePos);
            cubeBuffer.position(0);
            GLES20.glVertexAttribPointer(cubePos, 3, GLES20.GL_FLOAT, false, 0, cubeBuffer);
            for (Anchor anchor : placedAnchors) {
                if (anchor.getTrackingState() == TrackingState.TRACKING) {
                    anchor.getPose().toMatrix(model, 0);
                    Matrix.multiplyMM(viewModel, 0, cameraView, 0, model, 0);
                    Matrix.multiplyMM(mvp, 0, projection, 0, viewModel, 0);
                    GLES20.glUniformMatrix4fv(cubeMvp, 1, false, mvp, 0);
                    GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, 36);
                }
            }
            GLES20.glDisableVertexAttribArray(cubePos);
            GLES20.glDisable(GLES20.GL_DEPTH_TEST);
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
        if (localRoom != null) localRoom.close();
        if (session != null) session.close();
        super.onDestroy();
    }
}
