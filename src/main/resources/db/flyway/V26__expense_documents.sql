INSERT INTO page(page_code,menu_path,name_ko,name_en,name_vi,name_th,url,sort,parent_id,page_type,menu_visible,super_only,phase)
VALUES ('EXP-01','경영지원','비용정산','Expense claims','Expense claims','Expense claims','/dashboard/portal/expenses',35,100,'ADMIN',TRUE,FALSE,1);
INSERT INTO page_permission(page_id,role_group_id,can_view,can_create,can_edit,can_delete,can_download,can_send)
SELECT p.id,g.id,TRUE,g.code<>'VIEWER',g.code<>'VIEWER',FALSE,TRUE,FALSE
FROM page p CROSS JOIN role_group g WHERE p.page_code='EXP-01' AND g.code IN ('SUPER_ADMIN','MANAGEMENT','VIEWER');

CREATE TABLE expense_document (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 kind VARCHAR(16) NOT NULL,
 payload MEDIUMBLOB NOT NULL,
 version BIGINT NOT NULL DEFAULT 0,
 created_by BIGINT NOT NULL,
 updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
 CONSTRAINT fk_expense_actor FOREIGN KEY (created_by) REFERENCES admin_user(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
CREATE TABLE expense_evidence (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 document_id BIGINT NOT NULL,
 file_name VARCHAR(255) NOT NULL,
 file_path VARCHAR(1000) NOT NULL,
 byte_size BIGINT NOT NULL,
 CONSTRAINT fk_expense_evidence_document FOREIGN KEY (document_id) REFERENCES expense_document(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
