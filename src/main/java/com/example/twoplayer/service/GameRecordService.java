package com.example.twoplayer.service;

import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.example.twoplayer.entity.GameRecord;
import com.example.twoplayer.mapper.GameRecordMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class GameRecordService extends ServiceImpl<GameRecordMapper, GameRecord> {
    
    // 保存游戏记录
    public boolean saveGameRecord(GameRecord record) {
        return save(record);
    }
    
    // 获取玩家的游戏记录
    public List<GameRecord> getPlayerRecords(String playerId) {
        return lambdaQuery()
                .eq(GameRecord::getPlayer1Id, playerId)
                .or()
                .eq(GameRecord::getPlayer2Id, playerId)
                .orderByDesc(GameRecord::getEndTime)
                .list();
    }
    
    // 获取房间的游戏记录
    public GameRecord getRoomRecord(String roomId) {
        return lambdaQuery()
                .eq(GameRecord::getRoomId, roomId)
                .orderByDesc(GameRecord::getEndTime)
                .last("LIMIT 1")
                .one();
    }
    
    // 更新游戏结束信息
    public boolean updateGameEnd(String roomId, String winnerId, int durationSeconds) {
        GameRecord record = getRoomRecord(roomId);
        if (record != null) {
            record.setWinnerId(winnerId);
            record.setDurationSeconds(durationSeconds);
            record.setEndTime(LocalDateTime.now());
            record.setStatus("COMPLETED");
            return updateById(record);
        }
        return false;
    }
}