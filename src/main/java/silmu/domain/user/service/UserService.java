package silmu.domain.user.service;

import java.util.Locale;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import silmu.domain.user.entity.User;
import silmu.domain.user.repository.UserRepository;

@Service
@Transactional(readOnly = true)
public class UserService {
    private final UserRepository users;

    public UserService(UserRepository users) { this.users = users; }

    public Optional<User> findById(String id) {
        return users.findById(normalizeId(id));
    }

    public static String normalizeId(String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }
}
