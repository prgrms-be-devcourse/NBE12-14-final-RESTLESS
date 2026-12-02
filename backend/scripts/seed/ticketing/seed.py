"""공유 layout.json의 좌석을 로컬 compose MySQL에 추가한다."""
import json
import math
from pathlib import Path
import subprocess


def seed_sql():
    directory = Path(__file__).resolve().parent
    layout = json.loads((directory / 'layout.json').read_text())
    sections = {section['code'] for section in layout['sections']}
    seats = layout['seats']
    positions = {(s['sectionCode'], s['rowLabel'], s['seatNumber']) for s in seats}
    if len(seats) != 100 or len(positions) != len(seats):
        raise ValueError('샘플은 중복 없는 100석이어야 합니다.')
    for seat in seats:
        if seat['sectionCode'] not in sections or not all(math.isfinite(seat[k]) for k in ('x', 'y')):
            raise ValueError('구역과 좌표를 확인하세요.')
    # HEX 리터럴로 전달해 JSON 문자열의 SQL 인용·역슬래시 해석을 피한다.
    encoded = json.dumps(layout, ensure_ascii=False).encode().hex()
    return (f'SET @sample_layout_json = CONVERT(0x{encoded} USING utf8mb4);\n'
            + (directory / 'seed.sql').read_text() + extra_venues_sql())


# 공연장 선택 화면을 확인할 가상 공연장과 각 배치의 예매 미리보기 공연·회차.
# 배치마다 쓰는 구역을 정해 한 공연장에 배치가 여러 개인 경우도 만든다.
# (공연장 이름, 주소, [(구역 코드, 구역 이름, 층)], 열 수, 열당 좌석 수, [(배치 이름, [쓰는 구역 코드])])
EXTRA_VENUES = [
    ('아담 소극장 (가상)', '개발용 가상 공연장, 실제 시설과 무관', [('A', 'A구역', '1F'), ('B', 'B구역', '1F')], 4, 10,
     [('단일층 80석', ['A', 'B'])]),
    ('라운지 스테이지 (가상)', '개발용 가상 공연장, 실제 시설과 무관', [('L', '라운지석', '1F')], 6, 12,
     [('라운지 72석', ['L'])]),
    ('한강 아레나 (가상)', '개발용 가상 공연장, 실제 시설과 무관',
     [('A', 'A구역', '1F'), ('B', 'B구역', '1F'), ('C', 'C구역', '1F')], 10, 10,
     [('전체 개방 300석', ['A', 'B', 'C']), ('축소 운영 200석', ['A', 'B'])]),
    ('서울 돔 (가상)', '개발용 가상 공연장, 실제 시설과 무관',
     [('N', '북측', '1F'), ('E', '동측', '1F'), ('S', '남측', '1F'), ('W', '서측', '1F')], 12, 16,
     [('4면 개방 768석', ['N', 'E', 'S', 'W']), ('무대 정면 2면 384석', ['N', 'S'])]),
]


def extra_venues_sql():
    out = ['START TRANSACTION;']
    for n, (name, address, sections, rows, per_row, layouts) in enumerate(EXTRA_VENUES):
        v = f'@extra_venue_{n}'
        out.append(f"INSERT INTO venues (name, address, timezone, status, created_at) "
                   f"VALUES ('{name}', '{address}', 'Asia/Seoul', 'ACTIVE', @sample_now);")
        out.append(f'SET {v} = LAST_INSERT_ID();')
        values = ', '.join(f"({v}, '{c}', '{sn}', '{fl}', 'ACTIVE')" for c, sn, fl in sections)
        out.append(f'INSERT INTO venue_sections (venue_id, code, name, floor, status) VALUES {values};')
        out.append('CREATE TEMPORARY TABLE extra_seats (section_code VARCHAR(10), row_label VARCHAR(10), '
                   'seat_number VARCHAR(10), pos_x DECIMAL(10,2), pos_y DECIMAL(10,2), is_accessible BOOLEAN);')
        rows_sql = []
        for si, (code, _, _) in enumerate(sections):
            for r in range(1, rows + 1):
                for c in range(1, per_row + 1):
                    # 구역은 가로로 나란히, 열은 아래로 쌓는다. 좌표는 배치 미리보기용 격자다.
                    x = si * (per_row + 2) * 30 + c * 30
                    accessible = int(r == rows and c == 1)
                    rows_sql.append(f"('{code}', '{r}', '{c}', {x}, {r * 30}, {accessible})")
        out.append('INSERT INTO extra_seats VALUES ' + ', '.join(rows_sql) + ';')
        out.append(f"INSERT INTO venue_seats (venue_id, section_id, row_label, seat_number, is_accessible, status) "
                   f"SELECT {v}, section.id, e.row_label, e.seat_number, e.is_accessible, 'ACTIVE' "
                   f"FROM extra_seats e JOIN venue_sections section ON section.venue_id = {v} AND section.code = e.section_code "
                   f"ORDER BY e.section_code, CAST(e.row_label AS UNSIGNED), CAST(e.seat_number AS UNSIGNED);")
        for i, (layout_name, used) in enumerate(layouts, start=1):
            codes = ', '.join(f"'{c}'" for c in used)
            concert = f'@extra_concert_{n}_{i}'
            performance = f'@extra_performance_{n}_{i}'
            title = f'[로컬 샘플] {name} · {layout_name}'
            out.append(f"INSERT INTO venue_layouts (venue_id, layout_code, version, name, status, published_at) "
                       f"VALUES ({v}, 'EXTRA-{n + 1}-{i}', 1, '{layout_name}', 'PUBLISHED', @sample_now);")
            out.append(f"INSERT INTO layout_seats (layout_id, venue_seat_id, venue_id, section_label, row_label, "
                       f"seat_number, pos_x, pos_y, is_sellable) "
                       f"SELECT LAST_INSERT_ID(), seat.id, {v}, section.name, seat.row_label, seat.seat_number, e.pos_x, e.pos_y, TRUE "
                       f"FROM venue_seats seat JOIN venue_sections section ON section.id = seat.section_id "
                       f"JOIN extra_seats e ON e.section_code = section.code AND e.row_label = seat.row_label "
                       f"AND e.seat_number = seat.seat_number "
                       f"WHERE seat.venue_id = {v} AND section.code IN ({codes});")
            out.append(f"SET @extra_layout_{n}_{i} = LAST_INSERT_ID();")
            out.append(f"INSERT INTO concerts (venue_id, seller_id, title, status, created_at, description, "
                       f"period_start_date, period_end_date, duration_minutes, is_published, published_at, layout_id, "
                       f"booking_opens_at, ever_published) VALUES ({v}, @sample_seller_id, '{title}', 'SCHEDULED', "
                       f"@sample_now, '좌석 배치별 미리보기용 로컬 공연', DATE(@sample_now), "
                       f"DATE(@sample_now + INTERVAL 14 DAY), 120, TRUE, @sample_now, @extra_layout_{n}_{i}, "
                       f"@sample_now - INTERVAL 1 HOUR, TRUE);")
            out.append(f"SET {concert} = LAST_INSERT_ID();")
            layout = f'@extra_layout_{n}_{i}'
            with_display_name = (
                f"INSERT INTO concert_section_prices (concert_id, section_label, grade, price, display_name) "
                f"SELECT {concert}, sections.section_label, 'R', 100000, sections.section_label FROM "
                f"(SELECT DISTINCT section_label FROM layout_seats WHERE layout_id={layout}) sections"
            )
            without_display_name = (
                f"INSERT INTO concert_section_prices (concert_id, section_label, grade, price) "
                f"SELECT {concert}, sections.section_label, 'R', 100000 FROM "
                f"(SELECT DISTINCT section_label FROM layout_seats WHERE layout_id={layout}) sections"
            )
            with_display_name = "'" + with_display_name.replace("'", "''") + "'"
            without_display_name = "'" + without_display_name.replace("'", "''") + "'"
            out.append("SET @price_insert_sql = IF(EXISTS (SELECT 1 FROM information_schema.columns "
                       "WHERE table_schema=DATABASE() AND table_name='concert_section_prices' "
                       f"AND column_name='display_name'), {with_display_name}, {without_display_name});")
            out.append("PREPARE extra_price_stmt FROM @price_insert_sql;")
            out.append("EXECUTE extra_price_stmt;")
            out.append("DEALLOCATE PREPARE extra_price_stmt;")
            out.append(f"INSERT INTO performances (concert_id, venue_id, layout_id, starts_at, booking_opens_at, "
                       f"booking_closes_at, max_tickets_per_user, status) VALUES ({concert}, {v}, "
                       f"@extra_layout_{n}_{i}, @sample_now + INTERVAL 8 DAY, @sample_now - INTERVAL 1 HOUR, "
                       f"@sample_now + INTERVAL 7 DAY, 4, 'SCHEDULED');")
            out.append(f"SET {performance} = LAST_INSERT_ID();")
            out.append(f"INSERT INTO performance_seats (performance_id, layout_id, venue_seat_id, grade, price, "
                       f"status, current_hold_id) SELECT {performance}, @extra_layout_{n}_{i}, seat.venue_seat_id, "
                       f"price.grade, price.price, 'AVAILABLE', NULL FROM layout_seats seat "
                       f"JOIN concert_section_prices price ON price.concert_id={concert} "
                       f"AND price.section_label=seat.section_label WHERE seat.layout_id=@extra_layout_{n}_{i} "
                       f"AND seat.is_sellable=TRUE;")
            out.append(f"SELECT '{name}' AS venue, '{layout_name}' AS layout, {concert} AS concert_id, "
                       f"{performance} AS performance_id, COUNT(*) AS seat_count FROM performance_seats "
                       f"WHERE performance_id={performance};")
        out.append('DROP TEMPORARY TABLE extra_seats;')
    out.append('COMMIT;')
    out.append('SELECT v.name AS venue, l.name AS layout, COUNT(*) AS seats FROM venues v '
               'JOIN venue_layouts l ON l.venue_id = v.id JOIN layout_seats s ON s.layout_id = l.id '
               "WHERE l.layout_code LIKE 'EXTRA-%' GROUP BY v.id, l.id ORDER BY l.id;")
    return '\n' + '\n'.join(out) + '\n'


if __name__ == '__main__':
    repo = Path(__file__).resolve().parents[4]
    subprocess.run([
        'docker', 'compose', '-f', str(repo / 'backend/compose.yaml'), '--profile', 'dev',
        'exec', '-T', 'mysql', 'sh', '-c',
        'MYSQL_PWD="$MYSQL_PASSWORD" exec mysql --default-character-set=utf8mb4 --batch -u"$MYSQL_USER" "$MYSQL_DATABASE"',
    ], input=seed_sql(), text=True, check=True)
