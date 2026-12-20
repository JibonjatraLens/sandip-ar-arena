package com.sandip.arena;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.*;

public class LocalRoom {
    public interface Listener {
        void onMessage(String message);
        void onStatus(String status);
    }

    private static final int PORT = 40404;
    private ServerSocket server;
    private Socket client;
    private final ExecutorService workers = Executors.newCachedThreadPool();
    private volatile boolean running = false;
    private Listener listener;

    public LocalRoom(Listener listener) {
        this.listener = listener;
    }

    public void host(String roomCode) {
        workers.execute(() -> {
            try {
                server = new ServerSocket(PORT);
                running = true;
                listener.onStatus("HOST ACTIVE | PORT " + PORT);
                while (running) {
                    Socket socket = server.accept();
                    workers.execute(() -> handle(socket, roomCode));
                }
            } catch (IOException e) {
                listener.onStatus("HOST ERROR: " + e.getMessage());
            }
        });
    }

    private void handle(Socket socket, String roomCode) {
        try {
            BufferedReader in = new BufferedReader(
                new InputStreamReader(socket.getInputStream()));
            PrintWriter out = new PrintWriter(
                socket.getOutputStream(), true);

            String code = in.readLine();
            if (code == null || !roomCode.equals(code)) {
                out.println("ROOM_REJECTED");
                socket.close();
                return;
            }

            out.println("ROOM_JOINED");
            listener.onStatus("PLAYER CONNECTED");

            String line;
            while ((line = in.readLine()) != null) {
                listener.onMessage(line);
            }
        } catch (IOException e) {
            listener.onStatus("PLAYER DISCONNECTED");
        }
    }

    public void join(String hostIp, String roomCode) {
        workers.execute(() -> {
            try {
                client = new Socket();
                client.connect(new InetSocketAddress(hostIp, PORT), 5000);
                PrintWriter out = new PrintWriter(
                    client.getOutputStream(), true);
                BufferedReader in = new BufferedReader(
                    new InputStreamReader(client.getInputStream()));

                out.println(roomCode);
                String reply = in.readLine();

                if ("ROOM_JOINED".equals(reply)) {
                    listener.onStatus("CONNECTED TO HOST");
                    String line;
                    while ((line = in.readLine()) != null) {
                        listener.onMessage(line);
                    }
                } else {
                    listener.onStatus("WRONG ROOM CODE");
                    client.close();
                }
            } catch (IOException e) {
                listener.onStatus("CONNECTION FAILED");
            }
        });
    }

    public void send(String message) {
        workers.execute(() -> {
            try {
                if (client != null && client.isConnected()) {
                    new PrintWriter(client.getOutputStream(), true)
                        .println(message);
                }
            } catch (IOException e) {
                listener.onStatus("SEND FAILED");
            }
        });
    }

    public void close() {
        running = false;
        try {
            if (server != null) server.close();
            if (client != null) client.close();
        } catch (IOException ignored) {}
        workers.shutdownNow();
    }
}
