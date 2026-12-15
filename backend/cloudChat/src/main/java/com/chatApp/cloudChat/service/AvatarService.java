package com.chatApp.cloudChat.service;

import com.chatApp.cloudChat.event.AvatarChanged;
import com.chatApp.cloudChat.exception.UserNotFoundException;
import com.chatApp.cloudChat.model.UserAvatar;
import com.chatApp.cloudChat.repository.AvatarRepo;
import com.chatApp.cloudChat.repository.UsersRepo;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class AvatarService {
    public static final int MAX_BYTES = 256 * 1024;
    private static final int SIDE = 320;

    private final AvatarRepo avatars;
    private final UsersRepo users;
    private final ApplicationEventPublisher events;

    public AvatarService(AvatarRepo avatars, UsersRepo users, ApplicationEventPublisher events) {
        this.avatars = avatars;
        this.users = users;
        this.events = events;
    }

    @Transactional(readOnly = true)
    public Map<Long, byte[]> find(Collection<Long> ids) {
        if (ids.isEmpty() || ids.size() > 32) throw new IllegalArgumentException("Chọn từ 1 đến 32 tài khoản.");
        return avatars.findAllById(ids).stream().collect(Collectors.toMap(UserAvatar::getUserId, UserAvatar::getJpeg));
    }

    @Transactional
    public byte[] save(Long userId, byte[] input) {
        byte[] jpeg = normalize(input);
        users.locked(userId).filter(user -> !user.isDeleted())
                .orElseThrow(() -> new UserNotFoundException("Không tìm thấy tài khoản."));
        avatars.save(new UserAvatar(userId, jpeg));
        events.publishEvent(new AvatarChanged(userId));
        return jpeg;
    }

    // Read dimensions before decoding. Store only the square rendered pixels, without metadata.
    private static byte[] normalize(byte[] input) {
        if (input.length == 0 || input.length > MAX_BYTES) {
            throw new IllegalArgumentException("Dung lượng hình đại diện không hợp lệ.");
        }
        var reader = ImageIO.getImageReadersByFormatName("JPEG").next();
        try (var stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            reader.setInput(stream, true, true);
            if (reader.getWidth(0) != SIDE || reader.getHeight(0) != SIDE) {
                throw new IllegalArgumentException("Hình đại diện phải có kích thước 320 × 320 pixel.");
            }
            var image = reader.read(0);
            var bytes = new ByteArrayOutputStream();
            try (var output = new MemoryCacheImageOutputStream(bytes)) {
                ImageIO.write(image, "jpeg", output);
            }
            return bytes.toByteArray();
        } catch (IOException ex) {
            throw new IllegalArgumentException("Không đọc được ảnh JPEG. Hãy chọn ảnh khác.", ex);
        } finally {
            reader.dispose();
        }
    }
}
