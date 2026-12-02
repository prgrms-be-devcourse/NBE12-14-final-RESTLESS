import unittest

import seed


class ExtraVenueSeedTest(unittest.TestCase):
    def test_creates_one_preview_concert_and_performance_per_extra_layout(self):
        sql = seed.extra_venues_sql()

        self.assertEqual(len(seed.EXTRA_VENUES), 4)
        expected_layouts = sum(len(venue[-1]) for venue in seed.EXTRA_VENUES)
        self.assertEqual(expected_layouts, 6)
        self.assertEqual(sql.count("INSERT INTO concerts"), expected_layouts)
        self.assertEqual(sql.count("INSERT INTO performances"), expected_layouts)
        self.assertEqual(sql.count("INSERT INTO performance_seats"), expected_layouts)

    def test_does_not_create_a_ticketing_only_organizer(self):
        sql = seed.extra_venues_sql()

        self.assertNotIn("INSERT INTO users", sql)

    def test_handles_databases_before_or_after_section_display_name_removal(self):
        sql = seed.extra_venues_sql()

        self.assertIn("information_schema.columns", sql)
        self.assertIn("column_name='display_name'", sql)


if __name__ == "__main__":
    unittest.main()
