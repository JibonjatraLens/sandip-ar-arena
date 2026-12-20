const express = require("express");
const http = require("http");
const { Server } = require("socket.io");
const crypto = require("crypto");

const app = express();
const server = http.createServer(app);
const io = new Server(server, {
  cors: { origin: "*" }
});

const rooms = new Map();

app.get("/", (req, res) => {
  res.json({
    name: "SANDIP AR ARENA",
    status: "online",
    service: "Multiplayer Server"
  });
});

function makeCode() {
  let code;
  do {
    code = String(Math.floor(100000 + Math.random() * 900000));
  } while (rooms.has(code));
  return code;
}

function roomState(code) {
  const room = rooms.get(code);
  return {
    code,
    players: [...room.players.values()],
    totalPlayers: room.players.size
  };
}

io.on("connection", socket => {
  socket.on("create_room", ({ name } = {}, callback = () => {}) => {
    const code = makeCode();
    const player = {
      id: socket.id,
      name: String(name || "Player").slice(0, 20),
      score: 0
    };

    rooms.set(code, { players: new Map([[socket.id, player]]) });
    socket.join(code);
    socket.data.room = code;

    callback({ ok: true, ...roomState(code), playerId: socket.id });
    io.to(code).emit("room_update", roomState(code));
  });

  socket.on("join_room", ({ code, name } = {}, callback = () => {}) => {
    code = String(code || "").trim();
    const room = rooms.get(code);

    if (!room) return callback({ ok: false, error: "ROOM_NOT_FOUND" });
    if (room.players.size >= 8) return callback({ ok: false, error: "ROOM_FULL" });

    const player = {
      id: socket.id,
      name: String(name || "Player").slice(0, 20),
      score: 0
    };

    room.players.set(socket.id, player);
    socket.join(code);
    socket.data.room = code;

    callback({ ok: true, ...roomState(code), playerId: socket.id });
    io.to(code).emit("room_update", roomState(code));
  });

  socket.on("update_score", ({ score } = {}) => {
    const code = socket.data.room;
    const room = rooms.get(code);
    if (!room) return;

    const player = room.players.get(socket.id);
    if (!player) return;

    player.score = Math.max(0, Math.min(999999, Number(score) || 0));
    io.to(code).emit("score_update", roomState(code));
  });

  socket.on("disconnect", () => {
    const code = socket.data.room;
    const room = rooms.get(code);
    if (!room) return;

    room.players.delete(socket.id);
    if (room.players.size === 0) rooms.delete(code);
    else io.to(code).emit("room_update", roomState(code));
  });
});

const PORT = process.env.PORT || 3000;
server.listen(PORT, "0.0.0.0", () => {
  console.log(`SANDIP AR ARENA server running on ${PORT}`);
});
