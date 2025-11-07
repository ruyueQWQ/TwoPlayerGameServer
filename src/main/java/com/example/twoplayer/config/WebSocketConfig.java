package com.example.twoplayer.config;

import com.example.twoplayer.handler.GameWebSocketHandler;
import io.vertx.core.Vertx;
import io.vertx.core.http.HttpServer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;

import javax.annotation.PostConstruct;
import javax.annotation.PreDestroy;
import java.util.concurrent.CompletableFuture;

@Configuration
public class WebSocketConfig {
    
    private static final Logger logger = LoggerFactory.getLogger(WebSocketConfig.class);
    
    @Autowired
    @Lazy
    private Vertx vertx;
    
    @Autowired
    private GameWebSocketHandler gameWebSocketHandler;
    
    @Value("${websocket.port:8081}")
    private int websocketPort;
    
    private HttpServer httpServer;
    
    @PostConstruct
    public void startWebSocketServer() {
        httpServer = vertx.createHttpServer();
        
        // 配置WebSocket路径
        httpServer.webSocketHandler(ws -> {
            if ("/game".equals(ws.path())) {
                logger.info("New WebSocket connection request to /game");
                try {
                    // 接受WebSocket连接
                    ws.accept();
                    // 交给处理器处理
                    gameWebSocketHandler.handle(ws);
                } catch (Exception e) {
                    logger.error("Error handling WebSocket connection: {}", e.getMessage());
                    if (!ws.isClosed()) {
                        ws.close();
                    }
                }
            } else {
                logger.warn("WebSocket connection rejected for path: {}", ws.path());
                // 拒绝其他路径的连接
                ws.reject();
            }
        });
        
        // 添加基本的HTTP处理器，用于健康检查
        httpServer.requestHandler(req -> {
            if (req.path().equals("/ws-health")) {
                req.response()
                   .putHeader("content-type", "application/json")
                   .end("{\"status\":\"UP\"}");
            } else {
                req.response().setStatusCode(404).end();
            }
        });
        
        // 启动服务器
        CompletableFuture<Void> future = new CompletableFuture<>();
        httpServer.listen(websocketPort, "0.0.0.0", result -> {
            if (result.succeeded()) {
                logger.info("WebSocket server started on port {}", websocketPort);
                future.complete(null);
            } else {
                logger.error("Failed to start WebSocket server: {}", result.cause().getMessage());
                future.completeExceptionally(result.cause());
            }
        });
        
        try {
            future.join();
        } catch (Exception e) {
            throw new RuntimeException("Failed to start WebSocket server", e);
        }
    }
    
    @PreDestroy
    public void stopWebSocketServer() {
        logger.info("Shutting down WebSocket server");
        
        CompletableFuture<Void> closeFuture = new CompletableFuture<>();
        
        if (httpServer != null) {
            httpServer.close(result -> {
                if (result.succeeded()) {
                    logger.info("WebSocket server closed successfully");
                } else {
                    logger.error("Failed to stop WebSocket server: {}", result.cause().getMessage());
                }
                
                if (vertx != null) {
                    vertx.close(v -> closeFuture.complete(null));
                } else {
                    closeFuture.complete(null);
                }
            });
        } else if (vertx != null) {
            vertx.close(v -> closeFuture.complete(null));
        }
        
        // 等待关闭完成，但设置超时以防阻塞
        try {
            closeFuture.get();
        } catch (Exception e) {
            logger.error("Error during server shutdown: {}", e.getMessage());
        }
    }
    
    // Vertx Bean definition moved to VertxConfig class to avoid circular dependency
}