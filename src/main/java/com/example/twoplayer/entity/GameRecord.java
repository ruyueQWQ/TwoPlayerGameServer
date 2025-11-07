package com.example.twoplayer.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

@Data
@TableName("game_records")
public class GameRecord {
    
    @TableId(type = IdType.AUTO)
    private Long id;
    
    private String roomId;
    
    private String player1Id;
    private String player1Name;
    
    private String player2Id;
    private String player2Name;
    
    private String winnerId;
    
    private Integer durationSeconds;
    
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    
    private String status;
}