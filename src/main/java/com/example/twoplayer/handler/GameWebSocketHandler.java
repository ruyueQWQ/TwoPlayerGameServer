package com.example.twoplayer.handler;

import cn.hutool.core.util.StrUtil;
import com.example.twoplayer.game.Game;
import com.example.twoplayer.service.RoomService;
import io.vertx.core.Handler;
import io.vertx.core.buffer.Buffer;
import io.vertx.core.http.ServerWebSocket;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class GameWebSocketHandler implements Handler<ServerWebSocket> {
    
    private static final Logger logger = LoggerFactory.getLogger(GameWebSocketHandler.class);
    private final RoomService roomService;
    private final Map<String, ServerWebSocket> activeConnections = new ConcurrentHashMap<>();
    private final Map<String, String> playerNames = new ConcurrentHashMap<>(); // 存储玩家ID到名称的映射
    
    @Autowired
    public GameWebSocketHandler(RoomService roomService) {
        this.roomService = roomService;
    }
    
    @Override
    public void handle(ServerWebSocket socket) {
        // 生成唯一的玩家ID
        String playerId = UUID.randomUUID().toString();
        logger.info("New WebSocket connection established for player: {}", playerId);
        
        // 存储活跃连接
        activeConnections.put(playerId, socket);
        
        // 设置二进制消息处理
        socket.binaryMessageHandler(buffer -> {
            try {
                // 解析Protobuf消息
                Game.GameMessage message = Game.GameMessage.parseFrom(buffer.getBytes());
                logger.debug("Received message from player {}: {}", playerId, message.getType());
                
                // 存储玩家名称（如果有）
                if (StrUtil.isNotEmpty(message.getPlayerName())) {
                    playerNames.put(playerId, message.getPlayerName());
                }
                
                // 根据消息类型处理
                handleMessage(playerId, socket, message);
            } catch (Exception e) {
                logger.error("Error parsing message from player {}: {}", playerId, e.getMessage());
                // 发送错误消息给客户端
                sendErrorMessage(playerId, socket, "Message parsing error: " + e.getMessage());
            }
        });
        
        // 处理连接关闭
        socket.closeHandler(v -> {
            activeConnections.remove(playerId);
            playerNames.remove(playerId);
            logger.info("WebSocket connection closed for player: {}", playerId);
            
            // 通知房间服务玩家离开
            roomService.leaveRoomByPlayerId(playerId);
        });
        
        // 处理错误
        socket.exceptionHandler(e -> {
            logger.error("WebSocket error for player {}: {}", playerId, e.getMessage());
            // 确保资源被清理
            activeConnections.remove(playerId);
            playerNames.remove(playerId);
            roomService.leaveRoomByPlayerId(playerId);
        });
        
        // 发送连接成功消息
        Game.GameMessage welcomeMessage = Game.GameMessage.newBuilder()
                .setType(Game.MessageType.CONNECTION_ESTABLISHED)
                .setSenderId("SERVER")
                .setPlayerId(playerId)
                .build();
        
        try {
            socket.writeBinaryMessage(Buffer.buffer(welcomeMessage.toByteArray()));
        } catch (Exception e) {
            logger.error("Failed to send welcome message to player {}: {}", playerId, e.getMessage());
        }
    }
    
    private void handleMessage(String playerId, ServerWebSocket socket, Game.GameMessage message) {
        try {
            switch (message.getType()) {
                case CREATE_ROOM:
                    handleCreateRoom(playerId, socket, message);
                    break;
                case JOIN_ROOM:
                    handleJoinRoom(playerId, socket, message);
                    break;
                case PLAYER_MOVE:
                    handlePlayerMove(playerId, message);
                    break;
                case HEARTBEAT:
                    handleHeartbeat(playerId, socket);
                    break;
                case LEAVE_ROOM:
                    handleLeaveRoom(playerId, message.getRoomId());
                    break;
                case SET_PLAYER_NAME:
                    handleSetPlayerName(playerId, message.getPlayerName());
                    break;
                default:
                    logger.warn("Unknown message type: {}", message.getType());
                    sendErrorMessage(playerId, socket, "Unknown message type");
                    break;
            }
        } catch (Exception e) {
            logger.error("Error handling message for player {}: {}", playerId, e.getMessage());
            sendErrorMessage(playerId, socket, "Internal server error");
        }
    }
    
    private void handleSetPlayerName(String playerId, String playerName) {
        playerNames.put(playerId, playerName);
        logger.info("Player {} set name: {}", playerId, playerName);
        
        // 可以通知同房间其他玩家名称变更
    }
    
    private void sendErrorMessage(String playerId, ServerWebSocket socket, String errorMsg) {
        try {
            if (socket != null && !socket.isClosed()) {
                Game.GameMessage errorMessage = Game.GameMessage.newBuilder()
                        .setType(Game.MessageType.ERROR)
                        .setSenderId("SERVER")
                        .setErrorMessage(errorMsg)
                        .build();
                socket.writeBinaryMessage(Buffer.buffer(errorMessage.toByteArray()));
            }
        } catch (Exception e) {
            logger.error("Failed to send error message to player {}: {}", playerId, e.getMessage());
        }
    }
    
    private void handleCreateRoom(String playerId, ServerWebSocket socket, Game.GameMessage message) {
        // 使用消息中的玩家名称或默认名称
        String playerName = StrUtil.isNotEmpty(message.getPlayerName()) ? message.getPlayerName() : "Player_" + playerId.substring(0, 8);
        playerNames.put(playerId, playerName);
        
        String roomId = roomService.createRoom(playerId, playerName);
        
        if (roomId != null) {
            // 发送房间创建成功消息
            Game.GameMessage response = Game.GameMessage.newBuilder()
                        .setType(Game.MessageType.ROOM_CREATED)
                        .setRoomId(roomId)
                        .setSenderId(playerId)
                        .setRoomInfo(roomService.getRoomInfo(roomId))
                        .build();
            
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.writeBinaryMessage(Buffer.buffer(response.toByteArray()));
                }
                logger.info("Room created: {} by player: {}", roomId, playerId);
            } catch (Exception e) {
                logger.error("Failed to send room creation response: {}", e.getMessage());
            }
        } else {
            logger.error("Failed to create room for player: {}", playerId);
            sendErrorMessage(playerId, socket, "Failed to create room");
        }
    }
    
    private void handleJoinRoom(String playerId, ServerWebSocket socket, Game.GameMessage message) {
        String roomId = message.getRoomId();
        if (roomId == null || roomId.isEmpty()) {
            sendErrorMessage(playerId, socket, "Invalid room ID");
            return;
        }
        
        // 使用消息中的玩家名称或默认名称
        String playerName = StrUtil.isNotEmpty(message.getPlayerName()) ? message.getPlayerName() : "Player_" + playerId.substring(0, 8);
        playerNames.put(playerId, playerName);
        
        boolean joined = roomService.joinRoom(roomId, playerId, playerName, socket);
        
        if (joined) {
            // 发送房间加入成功消息
            Game.GameMessage response = Game.GameMessage.newBuilder()
                        .setType(Game.MessageType.ROOM_JOINED)
                        .setRoomId(roomId)
                        .setSenderId(playerId)
                        .setRoomInfo(roomService.getRoomInfo(roomId))
                        .build();
            
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.writeBinaryMessage(Buffer.buffer(response.toByteArray()));
                }
                
                // 广播给房间内其他玩家
                Game.GameMessage broadcastMessage = Game.GameMessage.newBuilder()
                        .setType(Game.MessageType.PLAYER_UPDATE)
                        .setRoomId(roomId)
                        .setSenderId(playerId)
                        .setRoomInfo(roomService.getRoomInfo(roomId))
                        .build();
                
                roomService.broadcastToRoom(roomId, broadcastMessage);
                logger.info("Player {} joined room {}", playerId, roomId);
            } catch (Exception e) {
                logger.error("Error after joining room: {}", e.getMessage());
            }
        } else {
            logger.warn("Player {} failed to join room: {}", playerId, roomId);
            
            // 发送加入失败消息
            Game.GameMessage errorMessage = Game.GameMessage.newBuilder()
                        .setType(Game.MessageType.JOIN_ROOM_FAILED)
                        .setSenderId("SERVER")
                        .setRoomId(roomId)
                        .setErrorMessage("Room not found or already full")
                        .build();
            
            try {
                if (socket != null && !socket.isClosed()) {
                    socket.writeBinaryMessage(Buffer.buffer(errorMessage.toByteArray()));
                }
            } catch (Exception e) {
                logger.error("Failed to send join failure message: {}", e.getMessage());
            }
        }
    }
    
    private void handlePlayerMove(String playerId, Game.GameMessage message) {
        if (message.hasPlayerMove() && StrUtil.isNotEmpty(message.getRoomId())) {
            // 确保消息包含正确的playerId
            Game.GameMessage.Builder builder = message.toBuilder().setSenderId(playerId);
            roomService.forwardPlayerMove(message.getRoomId(), builder.build());
        } else {
            logger.warn("Invalid player move message from player {}", playerId);
        }
    }
    
    private void handleHeartbeat(String playerId, ServerWebSocket socket) {
        try {
            // 回复心跳消息
            Game.GameMessage heartbeatResponse = Game.GameMessage.newBuilder()
                        .setType(Game.MessageType.HEARTBEAT_RESPONSE)
                        .setSenderId("SERVER")
                        .setTimestamp(System.currentTimeMillis())
                        .build();
            
            if (socket != null && !socket.isClosed()) {
                socket.writeBinaryMessage(Buffer.buffer(heartbeatResponse.toByteArray()));
            }
        } catch (Exception e) {
            logger.error("Failed to send heartbeat response to player {}: {}", playerId, e.getMessage());
        }
    }
    
    private void handleLeaveRoom(String playerId, String roomId) {
        if (roomId != null && !roomId.isEmpty()) {
            roomService.leaveRoom(roomId, playerId);
            logger.info("Player {} left room: {}", playerId, roomId);
        } else {
            // 尝试根据玩家ID查找房间并离开
            roomService.leaveRoomByPlayerId(playerId);
        }
    }
}