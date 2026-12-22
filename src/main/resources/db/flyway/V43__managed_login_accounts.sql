ALTER TABLE silmu_users ADD COLUMN auth_version BIGINT NOT NULL DEFAULT 0;

INSERT INTO role_group(code,name,description,super_admin)
VALUES ('INDIVIDUAL','개별 권한 사용자','페이지별 권한 관리에서 메뉴 권한을 지정합니다.',FALSE);

INSERT INTO page(page_code,menu_path,name_ko,name_en,name_vi,name_th,url,sort,parent_id,page_type,menu_visible,super_only,phase)
SELECT 'SYS-04','설정','계정 관리','Account Management','Quản lý tài khoản','จัดการบัญชี',
    '/dashboard/portal/accounts',40,id,'ADMIN',TRUE,TRUE,1 FROM page WHERE page_code='M-SYSTEM';
