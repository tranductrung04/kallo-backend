package com.healthcare.kallo.dto.response.admin;

import com.healthcare.kallo.model.auth.enums.AuthProvider;
import com.healthcare.kallo.model.auth.enums.Role;
import com.healthcare.kallo.model.auth.enums.UserStatus;
import java.time.Instant;
import java.util.UUID;

public record AdminUserListItem(
    UUID id,
    String email,
    String displayName,
    Role role,
    UserStatus status,
    boolean emailVerified,
    AuthProvider authProvider,
    boolean googleLinked,
    Instant createdAt) {}
