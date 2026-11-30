package silmu.portal.system;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;

public interface SettingRepository extends JpaRepository<Setting, String> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Setting s where s.key=:key")
    Optional<Setting> lock(@Param("key") String key);
}
