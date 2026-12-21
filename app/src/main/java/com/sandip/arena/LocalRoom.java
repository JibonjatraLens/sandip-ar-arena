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
    private PrintWriter clientOut;
    private final CopyOnWriteArrayList<PrintWriter> players =
        new CopyOnWriteArrayList<>();
    private final ExecutorService workers =
        Executors.newCachedThreadPool();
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
        PrintWriter out = null;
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
                listener.onMessage(line);
                broadcast(line, out);
            }
        } catch (IOException e) {
            listener.onStatus("PLAYER DISCONNECTED");
        } finally {
            if (out != null) players.remove(out);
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

    public void join(String hostIp, String roomCode, String playerName) {
        workers.execute(() -> {
            try {
                client = new Socket();
                client.connect(new InetSocketAddress(hostIp, PORT), 5000);
                clientOut = new PrintWriter(
                    client.getOutputStream(), true);
                BufferedReader in = new BufferedReader(
                    new InputStreamReader(client.getInputStream()));

                clientOut.println(roomCode);
                String reply = in.readLine();

                if ("ROOM_JOINED".equals(reply)) {
                    listener.onStatus("CONNECTED TO HOST");
                    clientOut.println("HELLO|" + playerName);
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
            if (running && server != null) {
                broadcast(message, null);
            } else if (clientOut != null) {
                clientOut.println(message);
            }
        });
    }

    public void close() {
        running = false;
        try {
            if (server != null) server.close();
            if (client != null) client.close();
        } catch (IOException ignored) {}
        players.clear();
        workers.shutdownNow();
    }
}
