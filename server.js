
const express = require("express");
const http = require("http");
const { Server } = require("socket.io");

const app = express();
const server = http.createServer(app);
const io = new Server(server);

app.use(express.static("public"));

const rooms = {};

io.on("connection", (socket) => {
  console.log("Player connected:", socket.id);

  socket.on("createRoom", (playerName) => {
    const roomCode = Math.random()
      .toString(36).substring(2, 7).toUpperCase();

    rooms[roomCode] = {
      players: []
    };

    socket.join(roomCode);

    const player = {
      id: socket.id,
      name: playerName || "Host"
    };

    rooms[roomCode].players.push(player);

    socket.emit("roomCreated", {
      roomCode,
      players: rooms[roomCode].players
    });
  });

  socket.on("joinRoom", ({ roomCode, playerName }) => {
    const room = rooms[roomCode];

    if (!room) {
      socket.emit("errorMessage", "Room not found!");
      return;
    }

    socket.join(roomCode);

    const player = {
      id: socket.id,
      name: playerName || "Player"
    };

    room.players.push(player);

    io.to(roomCode).emit("playerUpdate", room.players);
  });

  socket.on("disconnect", () => {
    for (const code in rooms) {
      rooms[code].players =
        rooms[code].players.filter(p => p.id !== socket.id);

      io.to(code).emit("playerUpdate", rooms[code].players);

      if (rooms[code].players.length === 0) {
        delete rooms[code];
      }
    }
  });
});

server.listen(3000, "0.0.0.0", () => {
  console.log("SANDIP AR ARENA running on port 3000");
});0

