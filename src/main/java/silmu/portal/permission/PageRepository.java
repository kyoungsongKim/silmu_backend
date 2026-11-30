package silmu.portal.permission;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PageRepository extends JpaRepository<Page, Long> {
    List<Page> findAllByOrderBySortAscIdAsc();
}
