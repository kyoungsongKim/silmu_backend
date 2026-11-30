-- Reference data only: no accounts, real business units, or fictional accounting codes.
INSERT INTO role_group(id,code,name,description,super_admin) VALUES
(1,'SUPER_ADMIN','슈퍼관리자','모든 페이지와 권한 관리',TRUE),
(2,'MANAGEMENT','경영지원 담당','경영지원 업무 담당',FALSE),
(3,'HEALTHCARE','헬스케어 담당','헬스케어 업무 담당',FALSE),
(4,'VIEWER','조회 전용','시스템 관리 외 조회와 다운로드',FALSE);

INSERT INTO page(id,page_code,menu_path,name_ko,name_en,name_vi,name_th,url,sort,parent_id,page_type,menu_visible,super_only,phase) VALUES
(100,'M-MGMT','','경영지원','Management Support','Hỗ trợ quản lý','สนับสนุนการบริหาร',NULL,10,NULL,'FOLDER',TRUE,FALSE,1),
(110,'M-CB-CON','경영지원','CB카드 계약','CB Card Contracts','Hợp đồng thẻ CB','สัญญาบัตร CB',NULL,10,100,'FOLDER',TRUE,FALSE,1),
(120,'M-CB-SET','경영지원','CB카드 정산','CB Card Settlement','Quyết toán thẻ CB','ชำระบัญชีบัตร CB',NULL,20,100,'FOLDER',TRUE,FALSE,1),
(130,'M-ACC','경영지원','빠른전표입력','Quick Voucher Entry','Nhập chứng từ nhanh','บันทึกใบสำคัญด่วน',NULL,30,100,'FOLDER',TRUE,FALSE,1),
(140,'M-PAY','경영지원','급여CAS정산','Payroll CAS Settlement','Quyết toán lương CAS','ชำระเงินเดือน CAS',NULL,40,100,'FOLDER',TRUE,FALSE,1),
(200,'M-HEALTH','','헬스케어','Healthcare','Chăm sóc sức khỏe','เฮลท์แคร์',NULL,20,NULL,'FOLDER',TRUE,FALSE,1),
(210,'M-CHECKUP','헬스케어','건강검진','Health Checkups','Khám sức khỏe','ตรวจสุขภาพ',NULL,10,200,'FOLDER',TRUE,FALSE,1),
(300,'M-SYSTEM','','시스템 관리','System','Hệ thống','ระบบ',NULL,30,NULL,'FOLDER',TRUE,TRUE,1),
(1,'COM-01','','관리자 로그인','Admin Login','Đăng nhập quản trị','เข้าสู่ระบบผู้ดูแล','/admin/login',0,NULL,'PUBLIC',FALSE,FALSE,1),
(2,'COM-02','','대시보드','Dashboard','Bảng điều khiển','แดชบอร์ด','/admin',1,NULL,'ADMIN',TRUE,FALSE,1),
(11,'CB-CON-01','경영지원 > CB카드 계약','계약 목록','Contracts','Danh sách hợp đồng','รายการสัญญา','/admin/cb/contracts',10,110,'ADMIN',TRUE,FALSE,1),
(12,'CB-CON-02','경영지원 > CB카드 계약','계약서 작성·발송','Create & Send Contract','Soạn & gửi hợp đồng','สร้างและส่งสัญญา','/admin/cb/contracts/edit',20,110,'ADMIN',TRUE,FALSE,1),
(13,'CB-CON-03','경영지원 > CB카드 계약','계약서 양식 관리','Contract Templates','Mẫu hợp đồng','แม่แบบสัญญา','/admin/cb/contract-templates',30,110,'ADMIN',TRUE,FALSE,1),
(21,'CB-SET-01','경영지원 > CB카드 정산','기본정보 관리','Cardholders','Thông tin chủ thẻ','ข้อมูลผู้ถือบัตร','/admin/cb/users',10,120,'ADMIN',TRUE,FALSE,1),
(22,'CB-SET-02','경영지원 > CB카드 정산','기본정보 등록·수정','Add / Edit Cardholder','Thêm / Sửa chủ thẻ','เพิ่ม / แก้ไขผู้ถือบัตร','/admin/cb/users/edit',10,21,'ADMIN',FALSE,FALSE,1),
(23,'CB-SET-03','경영지원 > CB카드 정산','거래내역 업로드','Upload Transactions','Tải lên giao dịch','อัปโหลดรายการ','/admin/cb/upload',20,120,'ADMIN',TRUE,FALSE,1),
(24,'CB-SET-04','경영지원 > CB카드 정산','정산서 발행·현황','Statements','Bảng quyết toán','ใบชำระบัญชี','/admin/cb/settlements',30,120,'ADMIN',TRUE,FALSE,1),
(25,'CB-SET-05','경영지원 > CB카드 정산','정산서 상세·승인','Statement Review','Duyệt bảng quyết toán','ตรวจใบชำระบัญชี','/admin/cb/settlements/view',10,24,'ADMIN',FALSE,FALSE,1),
(26,'CB-SET-06','경영지원 > CB카드 정산','연체 현황','Late Submissions','Nộp trễ hạn','การส่งล่าช้า','/admin/cb/late',40,120,'ADMIN',TRUE,FALSE,1),
(27,'CB-SET-07','경영지원 > CB카드 정산','엑셀 양식 관리','Excel Templates','Mẫu Excel','แม่แบบ Excel','/admin/cb/templates',50,120,'ADMIN',TRUE,FALSE,1),
(28,'CB-SET-08','경영지원 > CB카드 정산','거래내역 컬럼 매핑','Column Mapping','Ánh xạ cột','การจับคู่คอลัมน์','/admin/cb/mapping',60,120,'ADMIN',TRUE,FALSE,1),
(31,'ACC-01','경영지원 > 빠른전표입력','전표 입력','Voucher Entry','Nhập chứng từ','บันทึกใบสำคัญ','/admin/acc/quick',10,130,'ADMIN',TRUE,FALSE,2),
(32,'PAY-01','경영지원 > 급여CAS정산','CAS 정산','CAS Settlement','Quyết toán CAS','ชำระ CAS','/admin/pay/cas',10,140,'ADMIN',TRUE,FALSE,2),
(33,'HC-01','헬스케어 > 건강검진','검진 현황','Checkup Status','Tình trạng khám','สถานะการตรวจ','/admin/hc/checkup',10,210,'ADMIN',TRUE,FALSE,2),
(41,'SYS-01','시스템 관리','페이지별 권한 관리','Page Permissions','Phân quyền theo trang','สิทธิ์ตามหน้า','/admin/sys/permissions',10,300,'ADMIN',TRUE,TRUE,1),
(42,'SYS-02','시스템 관리','관리자 계정·그룹','Admin Accounts & Groups','Tài khoản & nhóm quản trị','บัญชีและกลุ่มผู้ดูแล','/admin/sys/admins',20,300,'ADMIN',TRUE,TRUE,1),
(43,'SYS-03','시스템 관리','환경설정','Settings','Cài đặt','การตั้งค่า','/admin/sys/settings',30,300,'ADMIN',TRUE,TRUE,1),
(51,'USR-01','','PIN 입력','Verify it''s you','Xác minh danh tính','ยืนยันตัวตน','/u/{token}',0,NULL,'CARD_USER',FALSE,FALSE,1),
(52,'USR-02','','내 정산서 작성','My settlement','Quyết toán của tôi','รายการชำระบัญชีของฉัน','/u/{token}/settlement',0,NULL,'CARD_USER',FALSE,FALSE,1),
(53,'USR-03','','계약서 확인·서명','CB Card Usage Agreement','Hợp đồng sử dụng thẻ CB','สัญญาการใช้บัตร CB','/u/{token}/contract',0,NULL,'CARD_USER',FALSE,FALSE,1);

-- Super administrators also bypass individual overrides in stage 2 permission checks.
INSERT INTO page_permission(page_id,role_group_id,can_view,can_create,can_edit,can_delete,can_download,can_send)
SELECT id,1,TRUE,TRUE,TRUE,TRUE,TRUE,TRUE FROM page WHERE page_type IN ('ADMIN','FOLDER');

INSERT INTO page_permission(page_id,role_group_id,can_view,can_create,can_edit,can_delete,can_download,can_send)
SELECT id,2,TRUE,TRUE,TRUE,FALSE,TRUE,TRUE FROM page
WHERE page_code='COM-02' OR page_code IN ('M-MGMT','M-CB-CON','M-CB-SET','M-ACC','M-PAY','ACC-01','PAY-01')
   OR page_code LIKE 'CB-CON-%' OR page_code LIKE 'CB-SET-%';

INSERT INTO page_permission(page_id,role_group_id,can_view,can_create,can_edit,can_delete,can_download,can_send)
SELECT id,3,TRUE,TRUE,TRUE,FALSE,TRUE,FALSE FROM page
WHERE page_code IN ('COM-02','M-HEALTH','M-CHECKUP','HC-01');

INSERT INTO page_permission(page_id,role_group_id,can_view,can_create,can_edit,can_delete,can_download,can_send)
SELECT id,4,TRUE,FALSE,FALSE,FALSE,TRUE,FALSE FROM page
WHERE page_type IN ('ADMIN','FOLDER') AND super_only=FALSE;

INSERT INTO setting(`key`,`value`) VALUES
('system.timezone','Asia/Seoul'),
('settlement.issue_day','1'),
('settlement.issue_time','09:00'),
('settlement.due_day','10'),
('settlement.due_time','23:59:59'),
('settlement.reminder_days','[7,9]'),
('settlement.reminder_time','09:00'),
('contract.link_valid_days','14'),
('contract.renewal_notice_days','30'),
('security.pin_max_failures','5'),
('security.pin_lock_minutes','30'),
('security.admin_idle_minutes','30'),
('mail.max_retries','3'),
-- TODO(자료 대기): example threshold from document; confirm internal renewal policy.
('contract.renewal_hold_late_count','3');

-- TODO(자료 대기): actual business units and expense categories/accounting codes.
-- TODO(자료 대기): Shinhan sample file -> tx_mapping; never activate a guessed mapping.
-- TODO(자료 대기): accounting workbook -> export_template.
-- TODO(자료 대기): approved contract clauses -> contract_template.
-- TODO(자료 대기): approved email text and SMTP sending limits.
