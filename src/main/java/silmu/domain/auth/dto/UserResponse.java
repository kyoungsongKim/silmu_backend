package silmu.domain.auth.dto;

import silmu.domain.user.entity.User;

public record UserResponse(String id, String name, String role) {
    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getName(), user.getRole());
    }
}
