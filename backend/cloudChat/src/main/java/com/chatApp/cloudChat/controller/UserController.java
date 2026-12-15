package com.chatApp.cloudChat.controller;

import com.chatApp.cloudChat.DTO.UpdatePasswordRequest;
import com.chatApp.cloudChat.DTO.UpdateUserRequest;
import com.chatApp.cloudChat.DTO.PublicUserResponse;
import com.chatApp.cloudChat.security.AppUserPrincipal;
import com.chatApp.cloudChat.service.UserService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/user")
public class UserController {
    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    // Exact matches only. Public profiles never include private email addresses.
    public record EmailLookup(String email) {}
    @PostMapping("/lookup")
    public java.util.List<PublicUserResponse> lookup(@RequestBody EmailLookup request) {
        String email = request.email();
        if (email == null || email.length() > 254 || !email.contains("@")) return java.util.List.of();
        return userService.findByUserEmail(email).map(PublicUserResponse::from).stream().toList();
    }

    @GetMapping("/{id}")
    public PublicUserResponse getUserById(@PathVariable Long id) {
        return userService.findPublicProfile(id);
    }

    //Get all users
    @GetMapping
    public PagedModel<PublicUserResponse> getUsers(Pageable pageable) {
        if (pageable.getSort().stream().anyMatch(order ->
                !order.getProperty().equals("id") && !order.getProperty().equals("username"))) {
            throw new IllegalArgumentException("Chỉ có thể sắp xếp theo ID hoặc tên người dùng.");
        }
        return new PagedModel<>(userService.getAll(pageable));
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> deleteMe(@AuthenticationPrincipal AppUserPrincipal principal) {
        userService.deleteByUserId(principal.getId());
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/me")
    public PublicUserResponse updateMyUsername(@AuthenticationPrincipal AppUserPrincipal principal,
                                         @Valid @RequestBody UpdateUserRequest request) {
        return userService.updateUsername(principal.getId(), request);
    }

    @PutMapping("/me/password")
    public ResponseEntity<Void> updateMyPassword(@AuthenticationPrincipal AppUserPrincipal principal,
                                                 @Valid @RequestBody UpdatePasswordRequest request) {
        userService.updatePassword(request, principal.getId());
        return ResponseEntity.noContent().build();
    }
}
