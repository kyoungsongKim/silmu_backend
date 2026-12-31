INSERT INTO mail_template(type,lang,subject,body)
SELECT 'CONTRACT_SIGN',languages.lang,
       '[CASBANK한국점] 2027년도 CB 카드 계약서 발송의 건',
       CONCAT('안녕하세요 CB 카드 이용고객님 :)',CHAR(10),CHAR(10),
              '2027년도 갱신 대상자분들은 계약서 내용 확인 후 1월 10일 이내 계약서 체결을 부탁드립니다.',CHAR(10),
              '문의사항이 있으신 경우 어하림에게 연락 부탁드립니다.',CHAR(10),
              '감사합니다.')
FROM (SELECT 'KO' AS lang UNION ALL SELECT 'EN' UNION ALL SELECT 'VI' UNION ALL SELECT 'TH') languages
ON DUPLICATE KEY UPDATE subject=VALUES(subject),body=VALUES(body);
