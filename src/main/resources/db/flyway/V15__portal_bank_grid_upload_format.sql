INSERT INTO tx_mapping(name, header_row, column_map, active)
VALUES ('은행 계좌 거래내역 (grid_exceldata)', 1,
    JSON_OBJECT('format', 'BANK_GRID', 'date', '거래일시', 'merchant', '내용',
        'amount', '출금액', 'approval', '', 'card', '', 'account', '',
        'dateFormat', 'uuuu.MM.dd HH:mm:ss'), TRUE);
