INSERT INTO expense_category(name_ko,name_en,name_vi,name_th,account_code,active,sort)
SELECT 'SMS 알림서비스 이용비','SMS notification service fee',
    'Phí dịch vụ thông báo SMS','ค่าบริการแจ้งเตือน SMS',NULL,TRUE,9999
WHERE NOT EXISTS (SELECT 1 FROM expense_category WHERE name_ko='SMS 알림서비스 이용비');
