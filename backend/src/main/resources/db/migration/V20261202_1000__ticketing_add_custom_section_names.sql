ALTER TABLE concert_section_prices
    ADD COLUMN display_name VARCHAR(50) NOT NULL DEFAULT '';

UPDATE concert_section_prices price
JOIN (
    SELECT id,
           ROW_NUMBER() OVER (
               PARTITION BY concert_id
               ORDER BY CASE WHEN section_label REGEXP '^[0-9]+(구역)?$' THEN 0 ELSE 1 END,
                        CASE WHEN section_label REGEXP '^[0-9]+(구역)?$'
                             THEN CAST(REPLACE(section_label, '구역', '') AS UNSIGNED) END,
                        section_label
           ) AS section_number
    FROM concert_section_prices
) ranked ON ranked.id = price.id
SET price.display_name = CAST(ranked.section_number AS CHAR)
WHERE price.display_name = '';

ALTER TABLE concert_section_prices
    ALTER COLUMN display_name DROP DEFAULT;

ALTER TABLE performance_seats
    ADD COLUMN section_name VARCHAR(50) NULL;

UPDATE performance_seats seat
JOIN performances performance ON performance.id = seat.performance_id
JOIN layout_seats layout_seat
    ON layout_seat.layout_id = seat.layout_id
    AND layout_seat.venue_seat_id = seat.venue_seat_id
JOIN concert_section_prices price
    ON price.concert_id = performance.concert_id
    AND price.section_label = layout_seat.section_label
SET seat.section_name = price.display_name;
