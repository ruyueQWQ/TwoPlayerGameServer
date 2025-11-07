package com.example.twoplayer.service;

import com.example.twoplayer.entity.GameRecord;
import com.example.twoplayer.game.Game;
import io.vertx.core.Vertx;
import io.vertx.core.http.ServerWebSocket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class RoomService {
    
    private static final Logger logger = LoggerFactory.getLogger(RoomService.class);
    private final Map<String, Room> rooms = new ConcurrentHashMap<>();
    private final Map<String, Player> players = new ConcurrentHashMap<>();
    private final Map<String, String> playerToRoomMap = new ConcurrentHashMap<>(); // playerId -> roomId
    private final AtomicInteger roomIdGenerator = new AtomicInteger(1000);
    private final Vertx vertx;
    private final GameRecordService gameRecordService;
    
    @Autowired
    public RoomService(Vertx vertx, GameRecordService gameRecordService) {
        this.vertx = vertx;
        this.gameRecordService = gameRecordService;
    }
    
    // 创建房间
    public String createRoom(String playerId, String playerName) {
        String roomId = String.valueOf(roomIdGenerator.incrementAndGet());
        Room room = new Room(roomId);
        rooms.put(roomId, room);
        return roomId;
    }
    
    // 加入房间
    public boolean joinRoom(String roomId, String playerId, String playerName, ServerWebSocket socket) {
        Room room = rooms.get(roomId);
        if (room == null) {
            return false;
        }
        
        if (room.getPlayers().size() >= 2) {
            return false;
        }
        
        Player player = new Player(playerId, playerName, socket);
        players.put(playerId, player);
        room.addPlayer(player);
        playerToRoomMap.put(playerId, roomId);
        
        // 如果房间已满，开始游戏
        if (room.getPlayers().size() == 2) {
            startGame(roomId);
            // 创建游戏记录
            createGameRecord(roomId);
        }
        
        return true;
    }
    
    // 离开房间
    public void leaveRoom(String roomId, String playerId) {
        Room room = rooms.get(roomId);
        if (room != null) {
            room.removePlayer(playerId);
            players.remove(playerId);
            playerToRoomMap.remove(playerId);
            
            if (room.getPlayers().isEmpty()) {
                rooms.remove(roomId);
                logger.info("Room {} removed as it's now empty", roomId);
            } else {
                // 通知房间内剩余玩家
                Game.GameMessage notification = Game.GameMessage.newBuilder()
                        .setType(Game.MessageType.PLAYER_UPDATE)
                        .setRoomId(roomId)
                        .setSenderId("SERVER")
                        .setRoomInfo(getRoomInfo(roomId))
                        .build();
                broadcastToRoom(roomId, notification);
                logger.info("Player {} left room {}, remaining players: {}", 
                        playerId, roomId, room.getPlayers().size());
            }
        }
    }
    
    // 根据玩家ID查找房间并离开
    public void leaveRoomByPlayerId(String playerId) {
        String roomId = playerToRoomMap.get(playerId);
        if (roomId != null) {
            leaveRoom(roomId, playerId);
        } else {
            // 玩家不在任何房间中，但仍需清理
            players.remove(playerId);
            logger.info("Player {} was not in any room, but connections cleared", playerId);
        }
    }
    
    // 开始游戏
    private void startGame(String roomId) {
        Room room = rooms.get(roomId);
        if (room != null) {
            room.setGameStarted(true);
            room.setStartTime(LocalDateTime.now());
            
            // 广播游戏开始消息
            Game.GameMessage gameStartMessage = Game.GameMessage.newBuilder()
                    .setType(Game.MessageType.GAME_STARTED)
                    .setRoomId(roomId)
                    .setSenderId("SERVER")
                    .setRoomInfo(getRoomInfo(roomId))
                    .build();
            broadcastToRoom(roomId, gameStartMessage);
        }
    }
    
    // 创建游戏记录
    private void createGameRecord(String roomId) {
        Room room = rooms.get(roomId);
        if (room != null && room.getPlayers().size() == 2) {
            List<Player> playerList = new ArrayList<>(room.getPlayers().values());
            Player player1 = playerList.get(0);
            Player player2 = playerList.get(1);
            
            GameRecord record = new GameRecord();
            record.setRoomId(roomId);
            record.setPlayer1Id(player1.getPlayerId());
            record.setPlayer1Name(player1.getPlayerName());
            record.setPlayer2Id(player2.getPlayerId());
            record.setPlayer2Name(player2.getPlayerName());
            record.setStartTime(room.getStartTime());
            record.setStatus("IN_PROGRESS");
            
            gameRecordService.saveGameRecord(record);
        }
    }
    
    // 广播消息到房间内所有玩家
    public void broadcastToRoom(String roomId, Game.GameMessage message) {
        Room room = rooms.get(roomId);
        if (room != null) {
            byte[] data = message.toByteArray();
            
            room.getPlayers().forEach((playerId, player) -> {
                if (!player.getSocket().isClosed()) {
                    try {
                        player.getSocket().writeBinaryMessage(io.vertx.core.buffer.Buffer.buffer(data));
                    } catch (Exception e) {
                        logger.error("Failed to send message to player {}: {}", playerId, e.getMessage());
                    }
                }
            });
        }
    }
    
    // 转发玩家移动信息
    public void forwardPlayerMove(String roomId, Game.GameMessage message) {
        Room room = rooms.get(roomId);
        if (room != null && message.hasPlayerMove() && room.isGameStarted()) {
            String senderId = message.getSenderId();
            byte[] data = message.toByteArray();
            
            // 更新本地玩家状态
            Player player = room.getPlayers().get(senderId);
            if (player != null && message.getPlayerMove().hasPosition()) {
                player.setPosition(message.getPlayerMove().getPosition());
                player.setRotation(message.getPlayerMove().getRotation());
            }
            
            // 转发给其他玩家
            room.getPlayers().forEach((playerId, targetPlayer) -> {
                if (!playerId.equals(senderId) && !targetPlayer.getSocket().isClosed()) {
                    try {
                        targetPlayer.getSocket().writeBinaryMessage(io.vertx.core.buffer.Buffer.buffer(data));
                    } catch (Exception e) {
                        logger.error("Failed to forward move to player {}: {}", playerId, e.getMessage());
                    }
                }
            });
            
            // 检查碰撞
            checkCollisions(roomId);
            
            // 检查游戏结束条件（例如玩家是否掉出平台）
            checkGameEndCondition(roomId);
        }
    }
    
    // 检查碰撞
    private void checkCollisions(String roomId) {
        Room room = rooms.get(roomId);
        if (room == null || room.getPlayers().size() != 2) {
            return;
        }
        
        List<Player> playerList = new ArrayList<>(room.getPlayers().values());
        Player player1 = playerList.get(0);
        Player player2 = playerList.get(1);
        
        // 简单的球体碰撞检测
        if (player1.getPosition() != null && player2.getPosition() != null) {
            float dx = player1.getPosition().getX() - player2.getPosition().getX();
            float dy = player1.getPosition().getY() - player2.getPosition().getY();
            float dz = player1.getPosition().getZ() - player2.getPosition().getZ();
            
            double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
            float collisionDistance = 1.0f; // 球体半径和
            
            if (distance < collisionDistance) {
                // 创建碰撞信息
                Game.CollisionInfo collisionInfo = Game.CollisionInfo.newBuilder()
                        .setPlayerId1(player1.getPlayerId())
                        .setPlayerId2(player2.getPlayerId())
                        .setCollisionPoint(Game.Position.newBuilder()
                                .setX((player1.getPosition().getX() + player2.getPosition().getX()) / 2)
                                .setY((player1.getPosition().getY() + player2.getPosition().getY()) / 2)
                                .setZ((player1.getPosition().getZ() + player2.getPosition().getZ()) / 2)
                                .build())
                        .setCollisionNormal(Game.Position.newBuilder()
                                .setX(dx / (float)distance)
                                .setY(dy / (float)distance)
                                .setZ(dz / (float)distance)
                                .build())
                        .setImpactForce((collisionDistance - (float)distance) * 10f)
                        .build();
                
                // 广播碰撞事件
                Game.GameMessage collisionMessage = Game.GameMessage.newBuilder()
                        .setType(Game.MessageType.PLAYER_UPDATE)
                        .setRoomId(roomId)
                        .setSenderId("SERVER")
                        .setCollisionInfo(collisionInfo)
                        .build();
                
                broadcastToRoom(roomId, collisionMessage);
            }
        }
    }
    
    // 检查游戏结束条件
    private void checkGameEndCondition(String roomId) {
        Room room = rooms.get(roomId);
        if (room == null || !room.isGameStarted()) {
            return;
        }
        
        String winnerId = null;
        String loserId = null;
        
        for (Map.Entry<String, Player> entry : room.getPlayers().entrySet()) {
            Player player = entry.getValue();
            // 检查玩家是否掉出平台（Y坐标小于-5）
            if (player.getPosition() != null && player.getPosition().getY() < -5f) {
                loserId = player.getPlayerId();
                // 找出获胜者（另一个玩家）
                for (String otherPlayerId : room.getPlayers().keySet()) {
                    if (!otherPlayerId.equals(loserId)) {
                        winnerId = otherPlayerId;
                        break;
                    }
                }
                break;
            }
        }
        
        if (winnerId != null && loserId != null) {
            endGame(roomId, winnerId, loserId);
        }
    }
    
    // 结束游戏
    private void endGame(String roomId, String winnerId, String loserId) {
        Room room = rooms.get(roomId);
        if (room == null) {
            return;
        }
        
        room.setGameStarted(false);
        LocalDateTime endTime = LocalDateTime.now();
        int durationSeconds = (int) (room.getStartTime().until(endTime, java.time.temporal.ChronoUnit.SECONDS));
        
        // 更新游戏记录
        gameRecordService.updateGameEnd(roomId, winnerId, durationSeconds);
        
        // 创建游戏结果
        Game.GameResult gameResult = Game.GameResult.newBuilder()
                .setWinnerId(winnerId)
                .setLoserId(loserId)
                .setDurationSeconds(durationSeconds)
                .setEndReason("Player fell off the platform")
                .build();
        
        // 广播游戏结束消息
        Game.GameMessage gameOverMessage = Game.GameMessage.newBuilder()
                .setType(Game.MessageType.GAME_OVER)
                .setRoomId(roomId)
                .setSenderId("SERVER")
                .setGameResult(gameResult)
                .build();
        
        broadcastToRoom(roomId, gameOverMessage);
        
        logger.info("Game ended in room {}: {} won, duration: {} seconds", 
                roomId, winnerId, durationSeconds);
    }
    
    // 获取房间信息
    public Game.RoomInfo getRoomInfo(String roomId) {
        Room room = rooms.get(roomId);
        if (room == null) {
            return null;
        }
        
        Game.RoomInfo.Builder roomInfoBuilder = Game.RoomInfo.newBuilder()
                .setRoomId(roomId)
                .setIsGameStarted(room.isGameStarted());
        
        // 注意：RoomInfo中没有hostPlayerId字段，删除相关设置
        
        room.getPlayers().forEach((playerId, player) -> {
            Game.PlayerInfo playerInfo = Game.PlayerInfo.newBuilder()
                    .setPlayerId(player.getPlayerId())
                    .setPlayerName(player.getPlayerName())
                    .setPlayerColor(player.getPlayerColor())
                    .setPosition(player.getPosition())
                    .setRotation(player.getRotation())
                    .build();
            roomInfoBuilder.addPlayers(playerInfo);
        });
        
        return roomInfoBuilder.build();
    }
    
    // 内部类：房间
    private class Room {
        private final String roomId;
        private final Map<String, Player> players = new HashMap<>();
        private boolean isGameStarted = false;
        private LocalDateTime startTime;
        
        public Room(String roomId) {
            this.roomId = roomId;
        }
        
        public void addPlayer(Player player) {
            players.put(player.getPlayerId(), player);
        }
        
        public void removePlayer(String playerId) {
            players.remove(playerId);
        }
        
        public Map<String, Player> getPlayers() {
            return players;
        }
        
        public boolean isGameStarted() {
            return isGameStarted;
        }
        
        public void setGameStarted(boolean gameStarted) {
            isGameStarted = gameStarted;
        }
        
        public LocalDateTime getStartTime() {
            return startTime;
        }
        
        public void setStartTime(LocalDateTime startTime) {
            this.startTime = startTime;
        }
    }
    
    // 内部类：玩家
    private class Player {
        private final String playerId;
        private final String playerName;
        private final ServerWebSocket socket;
        private final int playerColor;
        private Game.Position position;
        private float rotation;
        
        public Player(String playerId, String playerName, ServerWebSocket socket) {
            this.playerId = playerId;
            this.playerName = playerName;
            this.socket = socket;
            this.playerColor = new Random().nextInt(0xFFFFFF);
            // 初始化随机位置
            this.position = Game.Position.newBuilder()
                    .setX((float)(new Random().nextDouble() * 10 - 5))
                    .setY(0.5f)
                    .setZ((float)(new Random().nextDouble() * 10 - 5))
                    .build();
            this.rotation = 0;
        }
        
        public String getPlayerId() {
            return playerId;
        }
        
        public String getPlayerName() {
            return playerName;
        }
        
        public ServerWebSocket getSocket() {
            return socket;
        }
        
        public int getPlayerColor() {
            return playerColor;
        }
        
        public Game.Position getPosition() {
            return position;
        }
        
        public void setPosition(Game.Position position) {
            this.position = position;
        }
        
        public float getRotation() {
            return rotation;
        }
        
        public void setRotation(float rotation) {
            this.rotation = rotation;
        }
    }
}