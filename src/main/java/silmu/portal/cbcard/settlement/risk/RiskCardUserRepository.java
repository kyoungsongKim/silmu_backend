package silmu.portal.cbcard.settlement.risk;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface RiskCardUserRepository extends JpaRepository<RiskCardUser, Long> {
    @Query(value = """
            SELECT u.id AS id, u.name AS name, b.id AS businessUnitId, b.name AS businessUnitName,
                   COALESCE(s.missing_count,0) AS missingCount, u.created_at AS createdAt
            FROM card_user u JOIN business_unit b ON b.id=u.business_unit_id
            LEFT JOIN (
                SELECT card_user_id,COUNT(*) AS missing_count FROM settlement
                WHERE `year_month` BETWEEN :firstMonth AND :lastMonth
                  AND late_waived=FALSE AND (
                    (is_late=TRUE AND COALESCE(late_at,due_at)<:now)
                    OR submitted_at>due_at
                    OR (due_at<:now AND submitted_at IS NULL AND status IN ('ISSUED','DRAFT')))
                GROUP BY card_user_id
            ) s ON s.card_user_id=u.id
            ORDER BY u.name,u.id
            """, nativeQuery = true)
    List<RiskCandidate> candidates(@Param("firstMonth") String firstMonth,
                                  @Param("lastMonth") String lastMonth, @Param("now") LocalDateTime now);
}
