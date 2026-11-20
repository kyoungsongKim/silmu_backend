package silmu.domain.user.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import silmu.domain.user.entity.User;

public interface UserRepository extends JpaRepository<User, String> {}
