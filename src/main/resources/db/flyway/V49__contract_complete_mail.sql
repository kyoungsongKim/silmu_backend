INSERT INTO mail_template(type,lang,subject,body)
SELECT 'CONTRACT_COMPLETE',languages.lang,
       '[CASBANK한국점] CB카드 계약서 체결본 송부드립니다.',
       CONCAT('안녕하세요 CASBANK한국점 CB카드 담당입니다.',CHAR(10),CHAR(10),
              '서명해주신 계약서 체결본을 발송드립니다.',CHAR(10),
              '문의 사항이 있으신 경우 연락 부탁드립니다.',CHAR(10),
              '감사합니다.')
FROM (SELECT 'KO' AS lang UNION ALL SELECT 'EN' UNION ALL SELECT 'VI' UNION ALL SELECT 'TH') languages
ON DUPLICATE KEY UPDATE subject=VALUES(subject),body=VALUES(body);
