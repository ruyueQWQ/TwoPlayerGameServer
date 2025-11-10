# Unity 双人游戏客户端开发指南

本文档提供了基于Unity开发双人联机小游戏的详细指导，包括环境配置、网络连接、游戏逻辑实现等内容。本游戏的核心玩法是两个玩家在一个平台上互相碰撞推动对方，最终将对手推出平台获胜。
系统现已准备就绪，可以与Unity客户端进行集成测试。服务器支持创建房间、加入房间、实时玩家移动同步、碰撞检测和游戏结果保存等完整功能。
## 1. 技术架构概述
mvn clean install
mvn spring-boot:run
### 1.1 服务端架构
- **后端框架**: Spring Boot + Vert.x
- **数据持久化**: MyBatis Plus + MySQL
- **网络通信**: WebSocket + Protobuf
- **服务器WebSocket端口**: 8081
- **API端口**: 8080
- WebSocket服务：ws://localhost:8081/game
- HTTP API服务： http://localhost:8080
### 1.2 客户端架构
- **游戏引擎**: Unity 2021.3+ (推荐)
- **网络通信**: WebSocket-Sharp + Protobuf for Unity
- **渲染**: URP (通用渲染管线)

## 2. Unity项目设置

### 2.1 创建项目
1. 打开Unity Hub，创建一个新的3D项目
2. 设置项目名称为"TwoPlayerGameClient"
3. 选择适当的项目位置

### 2.2 安装必要的包

#### WebSocket库安装（使用Unity官方支持的方法）

1. **方案一：使用NuGetForUnity安装WebSocketSharp**
   - 首先在Unity中安装NuGetForUnity包：
     - 打开Package Manager
     - 点击"+" > "Add package from git URL"
     - 输入：`https://github.com/GlitchEnzo/NuGetForUnity.git`
   - 安装完成后，在Unity菜单栏选择"NuGet" > "Manage NuGet Packages"
   - 搜索并安装"WebSocketSharp-NonPreRelease"包

2. **方案二：手动下载WebSocketSharp DLL**
   - 从NuGet官网下载：https://www.nuget.org/packages/WebSocketSharp
   - 下载.nupkg文件，将其重命名为.zip并解压
   - 在lib/net45目录下找到websocket-sharp.dll
   - 将DLL复制到Unity项目的Assets/Plugins文件夹中

3. **方案三：使用现代WebSocket库 NativeWebSocket**
   - NativeWebSocket是一个活跃维护的库，支持所有主要Unity平台
   - 安装方法：
     - 打开Package Manager
     - 点击"+" > "Add package from git URL"
     - 输入：`https://github.com/endel/NativeWebSocket.git`
     - 如果上述方法失败，尝试：`https://github.com/endel/NativeWebSocket.git#upm`
   - 注意：确保URL中不包含多余的空格或引号
   - 注意：使用此库时，需要修改WebSocketManager脚本中的命名空间和API调用方式

#### Protobuf for Unity
1. 从GitHub下载最新版本的protobuf-unity：https://github.com/protocolbuffers/protobuf/releases/tag/v3.19.1
2. 下载protobuf-csharp-3.19.1.zip
3. 解压并将相关DLL添加到Unity项目的Assets/Plugins文件夹中

### 2.3 项目结构设置
```
Assets/
├── Scripts/
│   ├── Network/
│   ├── Gameplay/
│   ├── UI/
│   └── Utility/
├── Prefabs/
├── Scenes/
├── Materials/
├── Models/
└── Plugins/
```

## 3. Protobuf配置

### 3.1 获取.proto文件
从服务器项目中复制`game.proto`文件到Unity项目中。

### 3.2 生成C#代码
1. 下载protoc编译器(与服务端相同版本3.19.1)：https://github.com/protocolbuffers/protobuf/releases/tag/v3.19.1
2. 执行以下命令生成C#代码：

```bash
protoc --csharp_out=Assets/Scripts/Network/ game.proto
```

3. 在Unity中创建一个空的C#脚本文件`GameProtos.cs`，并将生成的代码粘贴进去

## 4. WebSocket连接管理

### 4.1 创建WebSocket管理器

```csharp
using System;
using System.Text;
using WebSocketSharp;
using UnityEngine;
using Game;

public class WebSocketManager : MonoBehaviour
{
    private static WebSocketManager _instance;
    public static WebSocketManager Instance => _instance;
    
    private WebSocket _webSocket;
    private bool _connected = false;
    private string _playerId;
    private string _roomId;
    
    // 事件定义
    public event Action<string> OnConnected;
    public event Action<GameMessage> OnMessageReceived;
    public event Action OnDisconnected;
    
    private void Awake()
    {
        if (_instance == null)
        {
            _instance = this;
            DontDestroyOnLoad(gameObject);
        }
        else
        {
            Destroy(gameObject);
        }
    }
    
    public void Connect(string serverUrl = "ws://localhost:8081/game")
    {
        _webSocket = new WebSocket(serverUrl);
        
        _webSocket.OnOpen += (sender, e) => {
            Debug.Log("WebSocket connected");
            _connected = true;
        };
        
        _webSocket.OnMessage += (sender, e) => {
            if (e.IsBinary)
            {
                HandleBinaryMessage(e.RawData);
            }
        };
        
        _webSocket.OnClose += (sender, e) => {
            Debug.Log("WebSocket disconnected: " + e.Reason);
            _connected = false;
            OnDisconnected?.Invoke();
        };
        
        _webSocket.OnError += (sender, e) => {
            Debug.LogError("WebSocket error: " + e.Message);
        };
        
        _webSocket.Connect();
    }
    
    private void HandleBinaryMessage(byte[] data)
    {
        try
        {
            GameMessage message = GameMessage.Parser.ParseFrom(data);
            
            // 处理连接建立消息，保存玩家ID
            if (message.Type == MessageType.CONNECTION_ESTABLISHED)
            {
                _playerId = message.PlayerId;
                OnConnected?.Invoke(_playerId);
            }
            
            // 处理房间创建消息
            if (message.Type == MessageType.ROOM_CREATED)
            {
                _roomId = message.RoomId;
            }
            
            // 通知所有订阅者
            OnMessageReceived?.Invoke(message);
        }
        catch (Exception ex)
        {
            Debug.LogError("Failed to parse protobuf message: " + ex.Message);
        }
    }
    
    public void SendMessage(GameMessage message)
    {
        if (!_connected || _webSocket == null)
        {
            Debug.LogError("Cannot send message: WebSocket not connected");
            return;
        }
        
        try
        {
            byte[] data = message.ToByteArray();
            _webSocket.Send(data);
        }
        catch (Exception ex)
        {
            Debug.LogError("Failed to send message: " + ex.Message);
        }
    }
    
    public void Disconnect()
    {
        if (_webSocket != null)
        {
            _webSocket.Close();
            _webSocket = null;
        }
        _connected = false;
    }
    
    // 创建房间
    public void CreateRoom(string playerName)
    {
        var message = GameMessage.CreateBuilder()
            .SetType(MessageType.CREATE_ROOM)
            .SetPlayerName(playerName)
            .Build();
        
        SendMessage(message);
    }
    
    // 加入房间
    public void JoinRoom(string roomId, string playerName)
    {
        var message = GameMessage.CreateBuilder()
            .SetType(MessageType.JOIN_ROOM)
            .SetRoomId(roomId)
            .SetPlayerName(playerName)
            .Build();
        
        SendMessage(message);
    }
    
    // 发送玩家移动
    public void SendPlayerMove(Position position, float rotation, Position velocity)
    {
        var playerMove = PlayerMove.CreateBuilder()
            .SetPosition(position)
            .SetRotation(rotation)
            .SetVelocity(velocity)
            .SetTimestamp(Time.time)
            .Build();
        
        var message = GameMessage.CreateBuilder()
            .SetType(MessageType.PLAYER_MOVE)
            .SetRoomId(_roomId)
            .SetPlayerMove(playerMove)
            .Build();
        
        SendMessage(message);
    }
    
    // 发送心跳
    public void SendHeartbeat()
    {
        var message = GameMessage.CreateBuilder()
            .SetType(MessageType.HEARTBEAT)
            .SetTimestamp(DateTimeOffset.UtcNow.ToUnixTimeMilliseconds())
            .Build();
        
        SendMessage(message);
    }
    
    public void LeaveRoom()
    {
        var message = GameMessage.CreateBuilder()
            .SetType(MessageType.LEAVE_ROOM)
            .SetRoomId(_roomId)
            .Build();
        
        SendMessage(message);
        _roomId = null;
    }
    
    private void OnDestroy()
    {
        Disconnect();
    }
}
```

## 5. 游戏核心逻辑实现

### 5.1 创建游戏管理器

```csharp
using System.Collections.Generic;
using UnityEngine;
using Game;

public class GameManager : MonoBehaviour
{
    [Header("References")]
    public Transform playerPrefab;
    public Transform opponentPrefab;
    public Transform platform;
    
    [Header("Settings")]
    public float moveSpeed = 5f;
    public float jumpForce = 7f;
    public float maxVelocity = 10f;
    
    private Dictionary<string, Transform> _players = new Dictionary<string, Transform>();
    private Transform _localPlayer;
    private Rigidbody _localPlayerRb;
    private string _localPlayerId;
    private bool _isGameStarted = false;
    
    private void Start()
    {
        WebSocketManager.Instance.OnMessageReceived += HandleNetworkMessage;
    }
    
    public void SetupLocalPlayer(string playerId)
    {
        _localPlayerId = playerId;
    }
    
    private void HandleNetworkMessage(GameMessage message)
    {
        switch (message.Type)
        {
            case MessageType.ROOM_JOINED:
            case MessageType.GAME_STARTED:
                UpdateRoomState(message.RoomInfo);
                break;
                
            case MessageType.PLAYER_UPDATE:
                if (message.HasCollisionInfo)
                {
                    HandleCollision(message.CollisionInfo);
                }
                break;
                
            case MessageType.PLAYER_MOVE:
                if (!message.SenderId.Equals(_localPlayerId) && _players.ContainsKey(message.SenderId))
                {
                    UpdateRemotePlayerPosition(message.SenderId, message.PlayerMove);
                }
                break;
                
            case MessageType.GAME_OVER:
                HandleGameOver(message.GameResult);
                break;
        }
    }
    
    private void UpdateRoomState(RoomInfo roomInfo)
    {
        foreach (var playerInfo in roomInfo.Players)
        {
            if (!_players.ContainsKey(playerInfo.PlayerId))
            {
                SpawnPlayer(playerInfo);
            }
            else
            {
                UpdatePlayerInfo(playerInfo);
            }
        }
        
        _isGameStarted = roomInfo.IsGameStarted;
    }
    
    private void SpawnPlayer(PlayerInfo playerInfo)
    {
        Transform prefab = playerInfo.PlayerId.Equals(_localPlayerId) ? playerPrefab : opponentPrefab;
        Transform player = Instantiate(prefab);
        
        // 设置初始位置和旋转
        if (playerInfo.HasPosition)
        {
            player.position = new Vector3(
                playerInfo.Position.X,
                playerInfo.Position.Y,
                playerInfo.Position.Z
            );
        }
        
        player.eulerAngles = new Vector3(0, playerInfo.Rotation, 0);
        
        // 设置颜色
        Renderer renderer = player.GetComponentInChildren<Renderer>();
        if (renderer != null)
        {
            renderer.material.color = new Color32(
                (byte)((playerInfo.PlayerColor >> 16) & 0xFF),
                (byte)((playerInfo.PlayerColor >> 8) & 0xFF),
                (byte)(playerInfo.PlayerColor & 0xFF),
                255
            );
        }
        
        // 设置玩家名称
        player.name = playerInfo.PlayerName;
        
        _players.Add(playerInfo.PlayerId, player);
        
        // 如果是本地玩家，初始化物理组件
        if (playerInfo.PlayerId.Equals(_localPlayerId))
        {
            _localPlayer = player;
            _localPlayerRb = player.GetComponent<Rigidbody>();
        }
    }
    
    private void UpdatePlayerInfo(PlayerInfo playerInfo)
    {
        if (_players.ContainsKey(playerInfo.PlayerId))
        {
            Transform player = _players[playerInfo.PlayerId];
            
            // 更新位置和旋转
            if (playerInfo.HasPosition)
            {
                player.position = new Vector3(
                    playerInfo.Position.X,
                    playerInfo.Position.Y,
                    playerInfo.Position.Z
                );
            }
            
            player.eulerAngles = new Vector3(0, playerInfo.Rotation, 0);
        }
    }
    
    private void UpdateRemotePlayerPosition(string playerId, PlayerMove move)
    {
        if (_players.ContainsKey(playerId))
        {
            Transform player = _players[playerId];
            
            // 平滑更新远程玩家位置（避免抖动）
            if (move.HasPosition)
            {
                Vector3 targetPos = new Vector3(
                    move.Position.X,
                    move.Position.Y,
                    move.Position.Z
                );
                
                // 使用插值平滑移动
                player.position = Vector3.Lerp(player.position, targetPos, 0.1f);
            }
            
            player.eulerAngles = new Vector3(0, move.Rotation, 0);
        }
    }
    
    private void HandleCollision(CollisionInfo collision)
    {
        // 应用碰撞力
        if (collision.PlayerId1.Equals(_localPlayerId) && _players.ContainsKey(collision.PlayerId2))
        {
            ApplyCollisionForce(_localPlayerRb, collision.CollisionNormal, collision.ImpactForce);
        }
        else if (collision.PlayerId2.Equals(_localPlayerId) && _players.ContainsKey(collision.PlayerId1))
        {
            // 反转力的方向
            Position reversedNormal = Position.CreateBuilder()
                .SetX(-collision.CollisionNormal.X)
                .SetY(-collision.CollisionNormal.Y)
                .SetZ(-collision.CollisionNormal.Z)
                .Build();
            
            ApplyCollisionForce(_localPlayerRb, reversedNormal, collision.ImpactForce);
        }
    }
    
    private void ApplyCollisionForce(Rigidbody rb, Position normal, float force)
    {
        Vector3 forceDirection = new Vector3(normal.X, normal.Y, normal.Z).normalized;
        rb.AddForce(forceDirection * force, ForceMode.Impulse);
    }
    
    private void HandleGameOver(GameResult result)
    {
        bool isWinner = result.WinnerId.Equals(_localPlayerId);
        string message = isWinner ? "You Win!" : "You Lose!";
        
        Debug.Log(message);
        // 显示游戏结束UI
        UIManager.Instance.ShowGameOver(message, result.DurationSeconds);
        
        _isGameStarted = false;
    }
    
    private void Update()
    {
        if (!_isGameStarted || _localPlayer == null || _localPlayerRb == null)
            return;
        
        // 玩家输入控制
        float horizontal = Input.GetAxis("Horizontal");
        float vertical = Input.GetAxis("Vertical");
        
        Vector3 movement = new Vector3(horizontal, 0, vertical) * moveSpeed;
        _localPlayerRb.AddForce(movement, ForceMode.Acceleration);
        
        // 限制最大速度
        if (_localPlayerRb.velocity.magnitude > maxVelocity)
        {
            _localPlayerRb.velocity = _localPlayerRb.velocity.normalized * maxVelocity;
        }
        
        // 跳跃控制
        if (Input.GetButtonDown("Jump") && IsGrounded())
        {
            _localPlayerRb.AddForce(Vector3.up * jumpForce, ForceMode.Impulse);
        }
        
        // 发送移动更新到服务器
        SendPlayerMoveUpdate();
        
        // 检查是否掉出平台
        if (_localPlayer.position.y < -10f)
        {
            // 玩家掉出平台，等待服务器判定
        }
    }
    
    private bool IsGrounded()
    {
        return Physics.Raycast(_localPlayer.position, Vector3.down, 1.1f);
    }
    
    private void SendPlayerMoveUpdate()
    {
        Position position = Position.CreateBuilder()
            .SetX(_localPlayer.position.x)
            .SetY(_localPlayer.position.y)
            .SetZ(_localPlayer.position.z)
            .Build();
        
        Position velocity = Position.CreateBuilder()
            .SetX(_localPlayerRb.velocity.x)
            .SetY(_localPlayerRb.velocity.y)
            .SetZ(_localPlayerRb.velocity.z)
            .Build();
        
        WebSocketManager.Instance.SendPlayerMove(position, _localPlayer.eulerAngles.y, velocity);
    }
}
```

### 5.2 创建UI管理器

```csharp
using UnityEngine;
using UnityEngine.UI;
using System.Collections;

public class UIManager : MonoBehaviour
{
    public static UIManager Instance;
    
    [Header("Main Menu")]
    public GameObject mainMenuPanel;
    public InputField playerNameInput;
    public InputField roomIdInput;
    public Button createRoomButton;
    public Button joinRoomButton;
    
    [Header("Game UI")]
    public GameObject gameUIPanel;
    public Text roomIdText;
    public Text playersCountText;
    public Text countdownText;
    
    [Header("Game Over")]
    public GameObject gameOverPanel;
    public Text gameOverMessageText;
    public Text durationText;
    public Button playAgainButton;
    public Button backToMenuButton;
    
    private void Awake()
    {
        if (Instance == null)
        {
            Instance = this;
            DontDestroyOnLoad(gameObject);
        }
        else
        {
            Destroy(gameObject);
        }
    }
    
    private void Start()
    {
        // 设置按钮事件
        createRoomButton.onClick.AddListener(OnCreateRoomClicked);
        joinRoomButton.onClick.AddListener(OnJoinRoomClicked);
        playAgainButton.onClick.AddListener(OnPlayAgainClicked);
        backToMenuButton.onClick.AddListener(OnBackToMenuClicked);
        
        // 初始显示主菜单
        ShowMainMenu();
        
        // 监听WebSocket事件
        WebSocketManager.Instance.OnMessageReceived += HandleNetworkMessage;
    }
    
    private void HandleNetworkMessage(Game.GameMessage message)
    {
        switch (message.Type)
        {
            case Game.MessageType.ROOM_CREATED:
                ShowRoomWaiting(message.RoomId, 1);
                break;
                
            case Game.MessageType.ROOM_JOINED:
                ShowRoomWaiting(message.RoomId, message.RoomInfo.CurrentPlayers);
                break;
                
            case Game.MessageType.GAME_STARTED:
                StartCoroutine(StartCountdown());
                break;
        }
    }
    
    private void OnCreateRoomClicked()
    {
        string playerName = playerNameInput.text.Trim();
        if (string.IsNullOrEmpty(playerName))
        {
            playerName = "Player_" + Random.Range(1000, 9999);
        }
        
        WebSocketManager.Instance.CreateRoom(playerName);
    }
    
    private void OnJoinRoomClicked()
    {
        string roomId = roomIdInput.text.Trim();
        string playerName = playerNameInput.text.Trim();
        
        if (string.IsNullOrEmpty(roomId))
        {
            Debug.LogError("Room ID cannot be empty");
            return;
        }
        
        if (string.IsNullOrEmpty(playerName))
        {
            playerName = "Player_" + Random.Range(1000, 9999);
        }
        
        WebSocketManager.Instance.JoinRoom(roomId, playerName);
    }
    
    private void OnPlayAgainClicked()
    {
        // 重置游戏状态并返回主菜单
        gameOverPanel.SetActive(false);
        ShowMainMenu();
    }
    
    private void OnBackToMenuClicked()
    {
        // 返回主菜单
        gameOverPanel.SetActive(false);
        ShowMainMenu();
    }
    
    public void ShowMainMenu()
    {
        mainMenuPanel.SetActive(true);
        gameUIPanel.SetActive(false);
        gameOverPanel.SetActive(false);
    }
    
    private void ShowRoomWaiting(string roomId, int playersCount)
    {
        mainMenuPanel.SetActive(false);
        gameUIPanel.SetActive(true);
        gameOverPanel.SetActive(false);
        
        roomIdText.text = "Room ID: " + roomId;
        playersCountText.text = "Players: " + playersCount + "/2";
    }
    
    private IEnumerator StartCountdown()
    {
        countdownText.gameObject.SetActive(true);
        countdownText.text = "3";
        yield return new WaitForSeconds(1f);
        
        countdownText.text = "2";
        yield return new WaitForSeconds(1f);
        
        countdownText.text = "1";
        yield return new WaitForSeconds(1f);
        
        countdownText.text = "GO!";
        yield return new WaitForSeconds(0.5f);
        
        countdownText.gameObject.SetActive(false);
    }
    
    public void ShowGameOver(string message, int durationSeconds)
    {
        gameOverPanel.SetActive(true);
        gameOverMessageText.text = message;
        
        int minutes = durationSeconds / 60;
        int seconds = durationSeconds % 60;
        durationText.text = string.Format("Duration: {0:00}:{1:00}", minutes, seconds);
    }
}
```

## 6. 场景设置

### 6.1 创建主场景
1. 创建一个新的3D场景
2. 添加平面作为游戏平台
3. 设置平台大小和位置
4. 添加光源
5. 创建空物体并添加GameManager、WebSocketManager和UIManager脚本
6. 创建UI画布并添加所有UI元素

### 6.2 玩家预制体设置
1. 创建两个玩家预制体（本地玩家和远程玩家）
2. 为每个预制体添加以下组件：
   - Transform
   - Rigidbody（设置适当的质量和阻力）
   - Collider（球体碰撞体）
   - MeshRenderer
3. 设置不同的默认材质以区分本地和远程玩家

## 7. 低延迟优化策略

### 7.1 网络优化
1. **使用二进制通信**：通过Protobuf使用二进制格式传输数据，减少带宽使用
2. **减少更新频率**：控制玩家位置更新的频率，例如每50ms发送一次
3. **优先级排序**：对消息进行优先级排序，确保关键操作（如碰撞）优先处理
4. **实现预测算法**：客户端预测玩家移动，减少延迟感

### 7.2 Unity优化
1. **减少绘制调用**：合并材质和网格，减少每帧的绘制调用次数
2. **使用对象池**：复用游戏对象，减少实例化和销毁操作
3. **LOD系统**：为模型实现细节层次系统（虽然在简单游戏中可能不是必须的）
4. **物理优化**：
   - 减少物理更新频率
   - 使用连续碰撞检测仅对快速移动的对象
   - 禁用不必要的刚体组件

### 7.3 客户端预测和权威服务器模型
1. **客户端预测**：本地玩家的移动立即在客户端执行，同时将移动指令发送到服务器
2. **服务器权威**：服务器维护游戏的真实状态，定期向客户端发送校正
3. **滞后补偿**：对于快速移动的物体，实现滞后补偿以提高碰撞检测的准确性

## 8. 心跳和断线重连机制

### 8.1 实现心跳机制
在WebSocketManager中添加心跳发送和接收处理：

```csharp
private float _lastHeartbeatTime;
private float _heartbeatInterval = 5f; // 5秒一次心跳
private bool _waitingForHeartbeatResponse = false;

private void Update()
{
    if (_connected && Time.time - _lastHeartbeatTime > _heartbeatInterval)
    {
        if (_waitingForHeartbeatResponse)
        {
            // 没有收到心跳响应，可能断开连接
            HandlePotentialDisconnect();
        }
        else
        {
            SendHeartbeat();
            _waitingForHeartbeatResponse = true;
            _lastHeartbeatTime = Time.time;
        }
    }
}

private void HandlePotentialDisconnect()
{
    Debug.LogWarning("No heartbeat response, attempting to reconnect...");
    Reconnect();
}

private void Reconnect()
{
    Disconnect();
    // 尝试重新连接
    Invoke("Connect", 1f);
}
```

## 9. 测试策略

### 9.1 本地测试
1. 启动服务器应用
2. 在Unity中运行游戏客户端
3. 使用Unity的多实例功能或启动两个Unity编辑器实例进行本地测试

### 9.2 网络测试
1. 将服务器部署到局域网服务器或云服务器
2. 在多台设备上运行客户端进行测试
3. 测试不同网络条件下的游戏体验

### 9.3 性能测试
1. 使用Unity Profiler监控性能
2. 测试高负载情况下（例如多个房间同时进行游戏）的性能
3. 测试不同设备上的运行效果

## 10. 注意事项

1. **Protobuf版本一致性**：确保Unity客户端使用的Protobuf版本与服务器端一致（3.19.1）
2. **防火墙配置**：确保服务器的8081端口可以被外部访问
3. **错误处理**：添加完善的错误处理机制，提高游戏的稳定性
4. **安全性**：考虑添加简单的身份验证机制，防止未授权访问
5. **数据同步**：注意处理网络延迟导致的数据同步问题，实现适当的插值和预测算法

## 11. 扩展功能建议

1. **聊天系统**：添加简单的文字聊天功能
2. **角色选择**：允许玩家选择不同的角色模型
3. **游戏统计**：记录并显示玩家的胜负记录
4. **排行榜**：实现全球或好友排行榜
5. **房间密码**：添加密码保护功能
6. **自定义游戏规则**：允许设置游戏时间、平台大小等参数

通过以上步骤，您可以实现一个低延迟的双人联机小游戏。本指南提供了基础框架，您可以根据实际需求进行调整和扩展。

本文档提供了在Unity中实现与Spring Boot + Vert.x服务器连接的双人推搡游戏客户端的详细步骤。

## 环境准备

### 1. 安装Protobuf插件

在Unity项目中使用Protobuf，建议使用以下方法：

1. 在Unity Package Manager中添加`com.google.protobuf`包
2. 或者通过NuGet安装Google.Protobuf (需要NuGet for Unity扩展)

### 2. 生成C# Proto文件

1. 下载与服务器相同版本的protoc编译器(3.19.1)
2. 使用以下命令生成C#代码：

```bash
protoc --csharp_out=Assets/Scripts/Proto game.proto
```

## 客户端架构

### 1. WebSocket管理器

创建一个WebSocket管理器来处理与服务器的连接：

```csharp
using System;
using System.Collections.Generic;
using System.Text;
using System.Threading.Tasks;
using UnityEngine;
using WebSocketSharp;

public class GameWebSocketManager : MonoBehaviour
{
    private static GameWebSocketManager instance;
    public static GameWebSocketManager Instance => instance;

    private WebSocket ws;
    private bool isConnected = false;
    private Dictionary<GameMessage.MessageType, Action<GameMessage>> messageHandlers = new Dictionary<GameMessage.MessageType, Action<GameMessage>>();
    private Queue<GameMessage> messageQueue = new Queue<GameMessage>();
    private bool isProcessingQueue = false;
    
    public string serverUrl = "ws://localhost:8081/game";
    public string PlayerId { get; private set; }
    public string CurrentRoomId { get; private set; }

    private void Awake()
    {
        if (instance != null && instance != this)
        {
            Destroy(gameObject);
            return;
        }
        instance = this;
        DontDestroyOnLoad(gameObject);
    }

    public async Task ConnectAsync()
    {
        try
        {
            ws = new WebSocket(serverUrl);
            ws.OnOpen += OnOpen;
            ws.OnMessage += OnMessage;
            ws.OnClose += OnClose;
            ws.OnError += OnError;

            // 生成玩家ID
            PlayerId = System.Guid.NewGuid().ToString();

            ws.Connect();

            // 等待连接成功
            int attempts = 0;
            while (!isConnected && attempts < 10)
            {
                await Task.Delay(100);
                attempts++;
            }

            if (!isConnected)
            {
                Debug.LogError("Failed to connect to server");
            }
        }
        catch (Exception e)
        {
            Debug.LogError($"Connection error: {e.Message}");
        }
    }

    public void Disconnect()
    {
        if (ws != null && ws.IsAlive)
        {
            ws.Close();
        }
    }

    // 发送消息
    public void SendMessage(GameMessage message)
    {
        if (!isConnected || ws == null || !ws.IsAlive)
        {
            Debug.LogError("Cannot send message: not connected");
            return;
        }

        try
        {
            byte[] data = message.ToByteArray();
            ws.Send(data);
        }
        catch (Exception e)
        {
            Debug.LogError($"Error sending message: {e.Message}");
        }
    }

    // 注册消息处理器
    public void RegisterHandler(GameMessage.MessageType messageType, Action<GameMessage> handler)
    {
        if (messageHandlers.ContainsKey(messageType))
        {
            messageHandlers[messageType] += handler;
        }
        else
        {
            messageHandlers[messageType] = handler;
        }
    }

    // 取消注册消息处理器
    public void UnregisterHandler(GameMessage.MessageType messageType, Action<GameMessage> handler)
    {
        if (messageHandlers.ContainsKey(messageType))
        {
            messageHandlers[messageType] -= handler;
            if (messageHandlers[messageType] == null)
            {
                messageHandlers.Remove(messageType);
            }
        }
    }

    private void OnOpen(object sender, System.EventArgs e)
    {
        Debug.Log("Connected to game server");
        isConnected = true;

        // 开始心跳
        StartCoroutine(SendHeartbeat());
    }

    private void OnMessage(object sender, MessageEventArgs e)
    {
        try
        {
            if (e.IsBinary)
            {
                GameMessage message = GameMessage.Parser.ParseFrom(e.RawData);
                
                // 将消息加入队列，在主线程处理
                lock (messageQueue)
                {
                    messageQueue.Enqueue(message);
                }
            }
        }
        catch (Exception ex)
        {
            Debug.LogError($"Error parsing message: {ex.Message}");
        }
    }

    private void OnClose(object sender, CloseEventArgs e)
    {
        Debug.Log($"Disconnected from server: {e.Reason}");
        isConnected = false;
    }

    private void OnError(object sender, ErrorEventArgs e)
    {
        Debug.LogError($"WebSocket error: {e.Message}");
    }

    private System.Collections.IEnumerator SendHeartbeat()
    {
        while (isConnected)
        {
            yield return new WaitForSeconds(5);
            SendHeartbeatMessage();
        }
    }

    private void SendHeartbeatMessage()
    {
        var message = GameMessage.CreateBuilder()
            .SetType(GameMessage.MessageType.HEARTBEAT)
            .SetSenderId(PlayerId)
            .Build();
        SendMessage(message);
    }

    private void Update()
    {
        // 处理消息队列
        if (messageQueue.Count > 0 && !isProcessingQueue)
        {
            ProcessMessageQueue();
        }
    }

    private async void ProcessMessageQueue()
    {
        isProcessingQueue = true;
        
        while (true)
        {
            GameMessage message = null;
            
            lock (messageQueue)
            {
                if (messageQueue.Count > 0)
                {
                    message = messageQueue.Dequeue();
                }
                else
                {
                    break;
                }
            }

            // 处理消息
            if (message != null && messageHandlers.ContainsKey(message.Type))
            {
                try
                {
                    messageHandlers[message.Type]?.Invoke(message);
                }
                catch (Exception e)
                {
                    Debug.LogError($"Error handling message {message.Type}: {e.Message}");
                }
            }
            else
            {
                Debug.LogWarning($"No handler for message type: {message.Type}");
            }
        }
        
        isProcessingQueue = false;
    }

    // 创建房间
    public void CreateRoom()
    {
        var message = GameMessage.CreateBuilder()
            .SetType(GameMessage.MessageType.CREATE_ROOM)
            .SetSenderId(PlayerId)
            .Build();
        SendMessage(message);
    }

    // 加入房间
    public void JoinRoom(string roomId)
    {
        this.CurrentRoomId = roomId;
        var message = GameMessage.CreateBuilder()
            .SetType(GameMessage.MessageType.JOIN_ROOM)
            .SetRoomId(roomId)
            .SetSenderId(PlayerId)
            .Build();
        SendMessage(message);
    }

    // 发送玩家移动信息
    public void SendPlayerMove(float x, float y, float z, float rotation, float velocityX, float velocityY)
    {
        if (string.IsNullOrEmpty(CurrentRoomId))
            return;

        var position = Position.CreateBuilder()
            .SetX(x)
            .SetY(y)
            .SetZ(z)
            .Build();

        var playerMove = PlayerMove.CreateBuilder()
            .SetPlayerId(PlayerId)
            .SetPosition(position)
            .SetRotation(rotation)
            .SetVelocityX(velocityX)
            .SetVelocityY(velocityY)
            .Build();

        var message = GameMessage.CreateBuilder()
            .SetType(GameMessage.MessageType.PLAYER_MOVE)
            .SetRoomId(CurrentRoomId)
            .SetSenderId(PlayerId)
            .SetPlayerMove(playerMove)
            .Build();
        SendMessage(message);
    }

    private void OnDestroy()
    {
        Disconnect();
    }
}
```

### 2. 游戏管理器

创建一个游戏管理器来处理游戏逻辑：

```csharp
using System.Collections.Generic;
using UnityEngine;

public class GameManager : MonoBehaviour
{
    public Transform playerPrefab;
    public Transform platformTransform;
    
    private Dictionary<string, GameObject> players = new Dictionary<string, GameObject>();
    private GameObject localPlayer;
    private Rigidbody localPlayerRb;
    
    private float moveSpeed = 5f;
    private float pushForce = 5f;
    private float lastSendTime;
    private float sendInterval = 0.05f; // 20Hz发送频率

    private void Start()
    {
        // 初始化WebSocket管理器
        StartCoroutine(InitializeConnection());
    }

    private System.Collections.IEnumerator InitializeConnection()
    {
        // 等待WebSocket管理器初始化
        yield return new WaitForSeconds(0.5f);
        
        // 连接服务器
        StartCoroutine(ConnectToServer());
    }

    private System.Collections.IEnumerator ConnectToServer()
    {
        yield return GameWebSocketManager.Instance.ConnectAsync();
        
        // 注册消息处理器
        RegisterMessageHandlers();
    }

    private void RegisterMessageHandlers()
    {
        GameWebSocketManager.Instance.RegisterHandler(GameMessage.MessageType.ROOM_CREATED, OnRoomCreated);
        GameWebSocketManager.Instance.RegisterHandler(GameMessage.MessageType.ROOM_JOINED, OnRoomJoined);
        GameWebSocketManager.Instance.RegisterHandler(GameMessage.MessageType.GAME_START, OnGameStart);
        GameWebSocketManager.Instance.RegisterHandler(GameMessage.MessageType.PLAYER_UPDATE, OnPlayerUpdate);
        GameWebSocketManager.Instance.RegisterHandler(GameMessage.MessageType.PLAYER_MOVE, OnPlayerMove);
        GameWebSocketManager.Instance.RegisterHandler(GameMessage.MessageType.ERROR, OnError);
    }

    // 创建房间按钮调用
    public void OnCreateRoomButtonClick()
    {
        GameWebSocketManager.Instance.CreateRoom();
    }

    // 加入房间按钮调用
    public void OnJoinRoomButtonClick(string roomId)
    {
        GameWebSocketManager.Instance.JoinRoom(roomId);
    }

    private void OnRoomCreated(GameMessage message)
    {
        Debug.Log($"Room created: {message.RoomId}");
        // 显示房间ID给玩家
        UIManager.Instance.ShowRoomId(message.RoomId);
    }

    private void OnRoomJoined(GameMessage message)
    {
        Debug.Log($"Joined room: {message.RoomId}");
        // 显示加入成功信息
        UIManager.Instance.ShowMessage("Successfully joined room");
    }

    private void OnGameStart(GameMessage message)
    {
        Debug.Log("Game started!");
        // 显示游戏开始界面
        UIManager.Instance.ShowGameUI();
        
        // 根据房间信息创建玩家
        if (message.HasRoomInfo)
        {
            foreach (var playerInfo in message.RoomInfo.Players)
            {
                CreatePlayer(playerInfo);
            }
        }
    }

    private void OnPlayerUpdate(GameMessage message)
    {
        if (message.HasRoomInfo)
        {
            // 更新玩家列表
            UpdatePlayerList(message.RoomInfo.Players);
        }
    }

    private void OnPlayerMove(GameMessage message)
    {
        if (!message.HasPlayerMove || players.ContainsKey(message.SenderId))
            return;

        var playerMove = message.PlayerMove;
        var player = players[message.SenderId];
        
        // 更新其他玩家的位置和旋转
        Vector3 newPosition = new Vector3(playerMove.Position.X, playerMove.Position.Y, playerMove.Position.Z);
        Quaternion newRotation = Quaternion.Euler(0, playerMove.Rotation, 0);
        
        // 使用平滑插值减少抖动
        player.transform.position = Vector3.Lerp(player.transform.position, newPosition, 0.1f);
        player.transform.rotation = Quaternion.Lerp(player.transform.rotation, newRotation, 0.1f);
        
        // 如果有刚体，设置速度
        Rigidbody rb = player.GetComponent<Rigidbody>();
        if (rb != null)
        {
            rb.velocity = new Vector3(playerMove.VelocityX, rb.velocity.y, playerMove.VelocityY);
        }
    }

    private void OnError(GameMessage message)
    {
        Debug.LogError($"Error: {message.ErrorMessage}");
        UIManager.Instance.ShowError(message.ErrorMessage);
    }

    private void CreatePlayer(PlayerInfo playerInfo)
    {
        Transform player = Instantiate(playerPrefab, platformTransform);
        players[playerInfo.PlayerId] = player.gameObject;
        
        // 设置玩家颜色
        Renderer renderer = player.GetComponentInChildren<Renderer>();
        if (renderer != null)
        {
            renderer.material.color = Color.HSVToRGB((float)(playerInfo.PlayerColor % 255) / 255f, 0.8f, 0.9f);
        }
        
        // 设置玩家名称
        TextMesh nameText = player.GetComponentInChildren<TextMesh>();
        if (nameText != null)
        {
            nameText.text = playerInfo.PlayerName;
        }
        
        // 如果是本地玩家
        if (playerInfo.PlayerId == GameWebSocketManager.Instance.PlayerId)
        {
            localPlayer = player.gameObject;
            localPlayerRb = localPlayer.GetComponent<Rigidbody>();
            // 添加相机跟随
            Camera.main.GetComponent<CameraFollow>().target = player;
        }
    }

    private void UpdatePlayerList(IEnumerable<PlayerInfo> playerInfos)
    {
        // 这里实现玩家列表的更新逻辑
    }

    private void Update()
    {
        if (localPlayer == null || localPlayerRb == null)
            return;

        // 玩家移动控制
        HandlePlayerMovement();
        
        // 定期发送位置更新
        if (Time.time - lastSendTime > sendInterval)
        {
            SendPositionUpdate();
            lastSendTime = Time.time;
        }
    }

    private void HandlePlayerMovement()
    {
        float horizontal = Input.GetAxis("Horizontal");
        float vertical = Input.GetAxis("Vertical");
        
        Vector3 movement = new Vector3(horizontal, 0, vertical) * moveSpeed;
        localPlayerRb.AddForce(movement, ForceMode.Acceleration);
        
        // 限制最大速度
        if (localPlayerRb.velocity.magnitude > 10f)
        {
            localPlayerRb.velocity = localPlayerRb.velocity.normalized * 10f;
        }
        
        // 旋转玩家朝向移动方向
        if (movement != Vector3.zero)
        {
            Quaternion targetRotation = Quaternion.LookRotation(movement);
            localPlayer.transform.rotation = Quaternion.Slerp(localPlayer.transform.rotation, targetRotation, 0.1f);
        }
    }

    private void SendPositionUpdate()
    {
        if (localPlayer == null || localPlayerRb == null)
            return;

        Vector3 pos = localPlayer.transform.position;
        float rot = localPlayer.transform.eulerAngles.y;
        Vector3 vel = localPlayerRb.velocity;
        
        GameWebSocketManager.Instance.SendPlayerMove(pos.x, pos.y, pos.z, rot, vel.x, vel.z);
    }

    // 处理碰撞
    private void OnCollisionEnter(Collision collision)
    {
        // 这里可以实现碰撞检测逻辑
        // 如果两个玩家碰撞，可以发送碰撞信息给服务器
    }
}
```

### 3. UI管理器

创建一个简单的UI管理器来处理用户界面：

```csharp
using UnityEngine;
using UnityEngine.UI;

public class UIManager : MonoBehaviour
{
    public static UIManager Instance;
    
    public GameObject mainMenuPanel;
    public GameObject gamePanel;
    public GameObject roomIdPanel;
    public GameObject errorPanel;
    
    public Text roomIdText;
    public Text messageText;
    public Text errorText;
    public InputField joinRoomInput;

    private void Awake()
    {
        Instance = this;
    }

    public void ShowRoomId(string roomId)
    {
        roomIdText.text = "Room ID: " + roomId;
        roomIdPanel.SetActive(true);
        mainMenuPanel.SetActive(false);
    }

    public void ShowMessage(string message)
    {
        messageText.text = message;
        // 可以添加淡入淡出效果
    }

    public void ShowError(string error)
    {
        errorText.text = error;
        errorPanel.SetActive(true);
        // 3秒后自动隐藏
        Invoke("HideError", 3f);
    }

    public void HideError()
    {
        errorPanel.SetActive(false);
    }

    public void ShowGameUI()
    {
        gamePanel.SetActive(true);
        mainMenuPanel.SetActive(false);
        roomIdPanel.SetActive(false);
    }

    public void OnCreateRoomButton()
    {
        GameManager.Instance.OnCreateRoomButtonClick();
    }

    public void OnJoinRoomButton()
    {
        if (!string.IsNullOrEmpty(joinRoomInput.text))
        {
            GameManager.Instance.OnJoinRoomButtonClick(joinRoomInput.text);
        }
        else
        {
            ShowError("Please enter room ID");
        }
    }
}
```

### 4. 相机跟随脚本

```csharp
using UnityEngine;

public class CameraFollow : MonoBehaviour
{
    public Transform target;
    public Vector3 offset = new Vector3(0, 10, -10);
    public float smoothSpeed = 0.125f;

    void LateUpdate()
    {
        if (target == null)
            return;

        Vector3 desiredPosition = target.position + offset;
        Vector3 smoothedPosition = Vector3.Lerp(transform.position, desiredPosition, smoothSpeed);
        transform.position = smoothedPosition;

        transform.LookAt(target);
    }
}
```

## 优化建议

### 1. 低延迟优化

1. **使用Delta Compression**：只发送位置变化的数据
2. **使用预测算法**：客户端预测其他玩家的移动
3. **帧率控制**：使用固定的发送频率(如20Hz)
4. **优先级排序**：重要更新优先发送

### 2. 网络连接管理

1. **断线重连机制**
2. **连接状态监控**
3. **心跳机制**：定期发送心跳包保持连接

### 3. 安全性考虑

1. **消息验证**：验证消息来源和完整性
2. **速率限制**：防止消息洪水攻击
3. **防作弊**：服务器端验证玩家位置和移动是否合法

## 部署说明

1. 确保服务器IP地址在Unity客户端中正确配置
2. 对于公网部署，需要配置端口转发
3. 考虑使用WebSocket Secure (wss) 加密连接

## 注意事项

1. Protobuf版本必须与服务器一致(3.19.1)
2. 确保在Unity中导入正确的Proto生成文件
3. 网络环境可能影响游戏体验，建议使用稳定的网络连接
4. 移动设备上可能需要额外的优化

---

以上是Unity客户端的基本实现指南。根据具体游戏需求，您可能需要进一步调整和扩展功能。