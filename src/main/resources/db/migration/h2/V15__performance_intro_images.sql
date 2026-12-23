-- KOPIS 상세(styurls)의 소개 이미지 주소. 한 줄에 하나.
-- null 은 아직 확인하지 않음, 빈 문자열은 이미지 없음. 상세 보충이 null 인 공연을 골라 채운다.
alter table performance add column intro_image_urls varchar(4000);
