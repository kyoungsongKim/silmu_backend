INSERT INTO page(page_code,menu_path,name_ko,name_en,name_vi,name_th,url,sort,parent_id,page_type,menu_visible,super_only,phase)
VALUES ('CB-PAY-01','CB 카드','지출결의','Payment resolutions','Payment resolutions','Payment resolutions','/dashboard/portal/payment-resolutions',95,120,'ADMIN',TRUE,FALSE,1);
INSERT INTO page_permission(page_id,role_group_id,can_view,can_create,can_edit,can_delete,can_download,can_send)
SELECT p.id,g.id,TRUE,g.code<>'VIEWER',FALSE,FALSE,TRUE,FALSE
FROM page p CROSS JOIN role_group g WHERE p.page_code='CB-PAY-01' AND g.code IN ('SUPER_ADMIN','MANAGEMENT','VIEWER');
