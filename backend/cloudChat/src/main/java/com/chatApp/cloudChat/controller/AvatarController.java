package com.chatApp.cloudChat.controller;

import com.chatApp.cloudChat.security.AppUserPrincipal;
import com.chatApp.cloudChat.service.AvatarService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/avatars")
public class AvatarController {
    private final AvatarService service;

    public AvatarController(AvatarService service) {
        this.service = service;
    }

    @GetMapping
    public ResponseEntity<Map<Long, byte[]>> list(@RequestParam List<Long> ids) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.find(ids));
    }

    @PutMapping(path = "/me", consumes = MediaType.IMAGE_JPEG_VALUE)
    public Map<Long, byte[]> update(@AuthenticationPrincipal AppUserPrincipal user, InputStream body) throws IOException {
        byte[] jpeg = service.save(user.getId(), body.readNBytes(AvatarService.MAX_BYTES + 1));
        return Map.of(user.getId(), jpeg);
    }
}
