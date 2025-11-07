package com.example.twoplayer.controller;

import com.example.twoplayer.game.Game;
import com.example.twoplayer.service.RoomService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class GameController {
    
    @Autowired
    private RoomService roomService;
    
    @GetMapping("/api/room/{roomId}")
    public ResponseEntity<?> getRoomStatus(@PathVariable String roomId) {
        Game.RoomInfo roomInfo = roomService.getRoomInfo(roomId);
        if (roomInfo != null) {
            return ResponseEntity.ok(roomInfo);
        } else {
            return ResponseEntity.notFound().build();
        }
    }
    
    @GetMapping("/api/health")
    public ResponseEntity<?> healthCheck() {
        return ResponseEntity.ok("Game server is running");
    }
}