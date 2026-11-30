INSERT INTO page(id,page_code,menu_path,name_ko,name_en,name_vi,name_th,url,sort,parent_id,page_type,menu_visible,super_only,phase)
VALUES(29,'CB-SET-09','경영지원 > CB카드 정산','사용금액 집계','Spending Summary','Tổng hợp chi tiêu','สรุปยอดใช้จ่าย','/admin/cb/spending',45,120,'ADMIN',TRUE,FALSE,1);
-- Inherit existing CB settlement folder permissions; do not override individual or group policies.
