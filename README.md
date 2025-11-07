# 双人联机推搡游戏服务器

这是一个基于Spring Boot + Vert.x + MyBatis Plus + MySQL + Protobuf的双人联机游戏服务器，支持两个玩家在同一个平台上互相碰撞推动对方，最终将对手推出平台获胜。

## 技术栈

- **后端框架**: Spring Boot 2.7.18
- **网络通信**: Vert.x 4.4.4 (WebSocket服务器)
- **数据持久化**: MyBatis Plus 3.5.5 + MySQL 8.0
- **数据序列化**: Protobuf 3.19.1
- **开发语言**: Java 8

## 功能特性

- **WebSocket实时通信**: 基于Vert.x实现的高性能WebSocket服务器
- **房间管理系统**: 支持创建房间、加入房间、离开房间功能
- **碰撞检测算法**: 基于服务器的权威碰撞检测和物理计算
- **游戏记录存储**: 自动保存游戏结果到MySQL数据库
- **健康检查接口**: 提供REST API接口用于健康检查和房间状态查询
- **低延迟优化**: 支持心跳机制和断线重连处理

## 项目结构

```
src/main/java/com/example/twoplayer/
├── config/           # 配置类（WebSocketConfig, VertxConfig等）
├── controller/       # REST API控制器
├── entity/           # 数据库实体类
├── game/             # 游戏相关类（由Protobuf生成）
├── handler/          # WebSocket消息处理器
├── mapper/           # MyBatis映射器
├── service/          # 业务逻辑服务
└── TwoPlayerGameServerApplication.java  # 应用程序入口
```

## 快速开始

### 环境要求

- JDK 1.8+
- Maven 3.6+
- MySQL 8.0+

### 数据库配置

1. 创建MySQL数据库：
```sql
CREATE DATABASE two_player_game DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
```

2. 创建游戏记录表：
```sql
CREATE TABLE game_records (
    id BIGINT AUTO_INCREMENT PRIMARY KEY,
    room_id VARCHAR(50) NOT NULL,
    player1_id VARCHAR(50) NOT NULL,
    player1_name VARCHAR(50) NOT NULL,
    player2_id VARCHAR(50) NOT NULL,
    player2_name VARCHAR(50) NOT NULL,
    winner_id VARCHAR(50) NOT NULL,
    duration_seconds INT NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
```

3. 修改`application.properties`文件中的数据库连接信息：
```properties
spring.datasource.url=jdbc:mysql://localhost:3306/two_player_game?useSSL=false&serverTimezone=UTC&characterEncoding=utf8
spring.datasource.username=root
spring.datasource.password=your_password
```

### 构建和运行

1. 编译项目：
```bash
mvn clean install
```

2. 运行应用：
```bash
mvn spring-boot:run
```

## 网络接口

### WebSocket接口

- **连接地址**: `ws://localhost:8081/game`
- **消息格式**: Protobuf二进制格式
- **主要消息类型**:
  - CREATE_ROOM: 创建游戏房间
  - JOIN_ROOM: 加入指定房间
  - PLAYER_MOVE: 玩家移动更新
  - LEAVE_ROOM: 离开房间
  - HEARTBEAT: 心跳消息

### REST API接口

- **健康检查**: `GET /api/health`
- **房间状态查询**: `GET /api/room/{roomId}`

## Protobuf消息定义

核心消息定义位于`src/main/proto/game.proto`文件中，包含以下主要数据结构：

- **MessageType**: 定义了所有支持的消息类型
- **Position**: 3D坐标位置
- **PlayerInfo**: 玩家信息
- **RoomInfo**: 房间信息
- **PlayerMove**: 玩家移动数据
- **CollisionInfo**: 碰撞信息
- **GameResult**: 游戏结果
- **GameMessage**: 主消息结构，包含所有可能的数据类型

## 游戏规则

1. 每个房间最多支持2名玩家
2. 当房间满员时，游戏自动开始
3. 玩家通过键盘控制角色移动和跳跃
4. 玩家之间可以互相碰撞推动
5. 当任一玩家掉出平台时，游戏结束，未掉出平台的玩家获胜
6. 游戏结果会自动保存到数据库

## 客户端开发

Unity客户端开发指南请参考：[UNITY_CLIENT_GUIDE.md](UNITY_CLIENT_GUIDE.md)