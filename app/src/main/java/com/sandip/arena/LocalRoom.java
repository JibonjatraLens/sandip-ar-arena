package com.sandip.arena;

import java.io.*;
import java.net.*;
import java.util.concurrent.*;
import java.util.concurrent.CopyOnWriteArrayList;

public class LocalRoom {
    public interface Listener {
        void onMessage(String message);
        void onStatus(String status);
    }

    private static final int PORT = 40404;
    private ServerSocket server;
    private Socket client;
    private volatile PrintWriter clientOut;
    private final CopyOnWriteArrayList<PrintWriter> players =
        new CopyOnWriteArrayList<>();
    private final ExecutorService workers =
        Executors.newCachedThreadPool();
    private volatile boolean running = false;
    private volatile boolean hostStarted = false;
    private Listener listener;

    public LocalRoom(Listener listener) {
        this.listener = listener;
    }

    public synchronized void host(String roomCode) {
        if (hostStarted) return;
        hostStarted = true;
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
                listener.onStatus("HOST STOPPED");
            } finally {
                running = false;
                hostStarted = false;
                if (server != null && !server.isClosed()) {
                    try { server.close(); } catch (IOException ignored) {}
                }
            }
        });
    }

    private void handle(Socket socket, String roomCode) {
        PrintWriter out = null;
        String playerName = null;
        try {
            BufferedReader in = new BufferedReader(
                new InputStreamReader(socket.getInputStream()));
            out = new PrintWriter(socket.getOutputStream(), true);

            if (!roomCode.equals(in.readLine())) {
                out.println("ROOM_REJECTED");
                socket.close();
                return;
            }

            out.println("ROOM_JOINED");
            players.add(out);
            listener.onStatus("PLAYER CONNECTED: " + players.size());

            String line;
            while ((line = in.readLine()) != null) {
                if (line.startsWith("HELLO|")) playerName = line.substring(6).trim();
                listener.onMessage(line);
                broadcast(line, out);
            }
        } catch (IOException e) {
            listener.onStatus("PLAYER DISCONNECTED");
        } finally {
            if (out != null) players.remove(out);
            if (playerName != null && !playerName.isEmpty()) {
                String leaveMessage = "LEAVE|" + playerName;
                listener.onMessage(leaveMessage);
                broadcast(leaveMessage, null);
            }
            try { socket.close(); } catch (IOException ignored) {}
        }
    }

    private void broadcast(String message, PrintWriter except) {
        for (PrintWriter p : players) {
            if (p != except) {
                p.println(message);
                if (p.checkError()) players.remove(p);
            }
        }
    }

    private volatile boolean reconnectEnabled = false;
    private volatile String savedHostIp, savedRoomCode, savedPlayerName;

    public synchronized void join(String hostIp, String roomCode, String playerName) {
        if (reconnectEnabled) return;
        savedHostIp = hostIp;
        savedRoomCode = roomCode;
        savedPlayerName = playerName;
        reconnectEnabled = true;
        workers.execute(this::connectLoop);
    }

    private void connectLoop() {
        while (reconnectEnabled) {
            Socket current = null;
            try {
                current = new Socket();
                client = current;
                current.connect(new InetSocketAddress(savedHostIp, PORT), 5000);
                clientOut = new PrintWriter(current.getOutputStream(), true);
                BufferedReader in = new BufferedReader(
                    new InputStreamReader(current.getInputStream()));
                clientOut.println(savedRoomCode);
                String reply = in.readLine();

                if (!"ROOM_JOINED".equals(reply)) {
                    listener.onStatus("WRONG ROOM CODE");
                    reconnectEnabled = false;
                    break;
                }

                listener.onStatus("CONNECTED TO HOST");
                clientOut.println("HELLO|" + savedPlayerName);
                String line;
                while (reconnectEnabled && (line = in.readLine()) != null) {
                    listener.onMessage(line);
                }
                if (reconnectEnabled)
                    listener.onStatus("CONNECTION LOST - RECONNECTING...");
            } catch (IOException e) {
                if (reconnectEnabled)
                    listener.onStatus("RECONNECTING TO ROOM...");
            } finally {
                clientOut = null;
                if (current != null) {
                    try { current.close(); } catch (IOException ignored) {}
                }
            }

            if (reconnectEnabled) {
                try { Thread.sleep(3000); }
                catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
    }

    public void send(String message) {
        workers.execute(() -> {
            if (running && server != null) {
                broadcast(message, null);
            } else if (clientOut != null) {
                clientOut.println(message);
            }
        });
    }

    public void close() {
        running = false;
        hostStarted = false;
        reconnectEnabled = false;
        try {
            if (server != null) server.close();
            if (client != null) client.close();
        } catch (IOException ignored) {}
        players.clear();
        workers.shutdownNow();
    }
}
