package silmu.portal.cbcard.contract;

import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface ContractReadRepository extends JpaRepository<ContractRecord,Long> {
    @Query(value="""
        SELECT c.id,c.card_user_id AS userId,u.name,b.name AS unit,c.status,
               c.contract_start AS contractStart,c.contract_end AS contractEnd,
               c.sent_at AS sentAt,c.signed_at AS signedAt,c.version,b.id AS businessUnitId,
               CAST(JSON_UNQUOTE(JSON_EXTRACT(c.content_snapshot,'$.previousLate')) AS SIGNED) AS previousLate
        FROM contract c JOIN card_user u ON u.id=c.card_user_id
        JOIN business_unit b ON b.id=u.business_unit_id
        WHERE c.deleted=FALSE
        ORDER BY c.contract_start DESC,c.id DESC
        """,nativeQuery=true)
    List<ContractListRow> listRows();

    List<ContractRecord> findByCardUserIdAndStatusAndDeletedFalseOrderByContractStartDescIdDesc(long userId,String status);
    boolean existsByCardUserId(long userId);

    @Query(value="SELECT pdf_path FROM signature WHERE contract_id=:id",nativeQuery=true)
    Optional<String> pdfPath(@Param("id")long id);

    @Query(value="SELECT name FROM card_user WHERE id=:id",nativeQuery=true)
    Optional<String> memberName(@Param("id")long id);
}
