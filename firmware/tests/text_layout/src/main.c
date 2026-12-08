/*
 * Text layout of the 128x64 display: accented strings in all the app's languages, a line longer
 * than the screen, more lines than fit, unknown characters and combining accents.
 */
#include <string.h>
#include <zephyr/ztest.h>

#include "font.h"
#include "screen.h"

static struct screen scr;

/* True when the 6x12 cell at (x, y) shows exactly the glyph of [cp]. */
static bool cell_is(int x, int y, uint32_t cp, bool inverse)
{
	const struct font_glyph *g = font_find(cp);

	if (g == NULL) {
		return false;
	}
	for (int row = 0; row < FONT_H; row++) {
		for (int col = 0; col < FONT_W; col++) {
			bool ink = (g->rows[row] >> (7 - col)) & 1;

			if (screen_pixel(&scr, x + col, y + row) != (ink != inverse)) {
				return false;
			}
		}
	}
	return true;
}

static bool cell_blank(int x, int y)
{
	for (int row = 0; row < FONT_H; row++) {
		for (int col = 0; col < FONT_W; col++) {
			if (screen_pixel(&scr, x + col, y + row)) {
				return false;
			}
		}
	}
	return true;
}

static int ink_in_rows(int y0, int y1)
{
	int ink = 0;

	for (int y = y0; y < y1; y++) {
		for (int x = 0; x < SCREEN_W; x++) {
			ink += screen_pixel(&scr, x, y);
		}
	}
	return ink;
}

static void draw(const char *s)
{
	screen_clear(&scr);
	screen_text(&scr, 1, 0, (const uint8_t *)s, strlen(s), SCREEN_COLUMNS, 1, false);
}

ZTEST(text_layout, test_every_accented_letter_of_the_apps_languages_has_its_own_glyph)
{
	/* pt, de, fr, it, es, plus the euro sign and typographic quotes common in notifications. */
	static const char *const lines[] = {
		"ãõáéíóúâêôàç ÃÕÁÉÍÓÚÂÊÔÀÇ",
		"äöüß ÄÖÜ",
		"éèêëàâîïôûùüÿçœæ ÉÈÊËÀÂÎÏÔÛÙÜŸÇŒÆ",
		"àèéìíîòóùú ÀÈÉÌÍÎÒÓÙÚ",
		"áéíóúñü¿¡ ÁÉÍÓÚÑÜ",
		"€ “” ‘’ „ – — … •",
	};

	for (size_t i = 0; i < ARRAY_SIZE(lines); i++) {
		const uint8_t *s = (const uint8_t *)lines[i];
		size_t len = strlen(lines[i]);
		size_t at = 0;

		while (at < len) {
			uint32_t cp;

			at += utf8_next(s + at, len - at, &cp);
			zassert_not_null(font_find(cp), "U+%04X has no glyph", cp);
		}
	}
}

ZTEST(text_layout, test_an_accented_string_is_drawn_glyph_by_glyph)
{
	draw("Olá João, café!");
	static const uint32_t want[] = {'O', 'l', 0xE1, ' ', 'J', 'o', 0xE3, 'o', ',', ' ', 'c', 'a', 'f', 0xE9, '!'};

	for (size_t i = 0; i < ARRAY_SIZE(want); i++) {
		zassert_true(cell_is(1 + (int)i * FONT_W, 0, want[i], false), "cell %zu", i);
	}
	zassert_true(cell_blank(1 + ARRAY_SIZE(want) * FONT_W, 0));
	/* The accent is really drawn: á differs from a. */
	zassert_false(cell_is(1 + 2 * FONT_W, 0, 'a', false));
}

ZTEST(text_layout, test_a_line_longer_than_the_screen_is_cut_at_a_whole_character)
{
	/* 25 characters, accented ones at the cut: only the first 21 are drawn. */
	const char *s = "ééééééééééééééééééééééééé";

	screen_clear(&scr);
	int drawn = screen_text(&scr, 1, 0, (const uint8_t *)s, strlen(s), SCREEN_COLUMNS, 1, false);

	zassert_equal(drawn, SCREEN_COLUMNS);
	zassert_true(cell_is(1 + 20 * FONT_W, 0, 0xE9, false), "the 21st is whole");
	for (int x = 1 + SCREEN_COLUMNS * FONT_W; x < SCREEN_W; x++) {
		for (int y = 0; y < FONT_H; y++) {
			zassert_false(screen_pixel(&scr, x, y), "nothing past column 21");
		}
	}
}

ZTEST(text_layout, test_unknown_characters_show_the_replacement_glyph)
{
	/* A CJK character (3 bytes) and an emoji (4 bytes): neither is in the font. */
	draw("a中😀b");
	zassert_true(cell_is(1, 0, 'a', false));
	zassert_true(cell_is(1 + FONT_W, 0, FONT_REPLACEMENT, false));
	zassert_true(cell_is(1 + 2 * FONT_W, 0, FONT_REPLACEMENT, false));
	zassert_true(cell_is(1 + 3 * FONT_W, 0, 'b', false), "the text after them keeps its place");
}

ZTEST(text_layout, test_a_combining_accent_takes_no_cell)
{
	/* "e" plus U+0301: one cell, the plain letter (the app sends precomposed text). */
	draw("e\xcc\x81x");
	zassert_true(cell_is(1, 0, 'e', false));
	zassert_true(cell_is(1 + FONT_W, 0, 'x', false));
}

ZTEST(text_layout, test_a_page_shows_the_label_bar_and_at_most_four_lines)
{
	static const char label[] = "Ana";
	static const char lines[] = "um\ndois\ntrês\nquatro\ncinco\n";
	struct ouver_page page = {
		.kind = 0,
		.label = (const uint8_t *)label,
		.label_len = sizeof(label) - 1,
		.lines = (const uint8_t *)lines,
		.lines_len = sizeof(lines) - 1,
	};

	screen_page(&scr, &page);
	/* Label: inverted, in the top bar. */
	zassert_true(cell_is(1, 0, 'A', true));
	zassert_true(screen_pixel(&scr, 127, 0), "the bar spans the width");
	/* Lines below it, one every 13 px. */
	int top = SCREEN_LABEL_H + 1;

	zassert_true(cell_is(1, top, 'u', false));
	zassert_true(cell_is(1 + 2 * FONT_W, top + 2 * SCREEN_LINE_PITCH, 0xEA, false), "três");
	zassert_true(cell_is(1, top + 3 * SCREEN_LINE_PITCH, 'q', false));
	zassert_equal(top + 3 * SCREEN_LINE_PITCH + FONT_H, SCREEN_H, "four lines fill the screen exactly");

	/* Without a label the lines are centred, and the fifth, which would still fit, is not shown. */
	page.label_len = 0;
	screen_page(&scr, &page);
	int bare = (SCREEN_H - SCREEN_ROWS * SCREEN_LINE_PITCH) / 2;

	zassert_true(cell_is(1, bare, 'u', false));
	zassert_true(cell_is(1, bare + 3 * SCREEN_LINE_PITCH, 'q', false));
	zassert_equal(ink_in_rows(bare + 3 * SCREEN_LINE_PITCH + FONT_H, SCREEN_H), 0, "no fifth line");
}

ZTEST(text_layout, test_a_page_without_label_or_lines_is_blank)
{
	struct ouver_page page = {.kind = 0, .label = (const uint8_t *)"", .lines = (const uint8_t *)""};

	screen_page(&scr, &page);
	zassert_equal(ink_in_rows(0, SCREEN_H), 0);
}

ZTEST(text_layout, test_the_passkey_shows_six_large_digits)
{
	screen_passkey(&scr, 42);
	/* 000042, each digit at twice the size: check one source pixel of the 4 and the 0. */
	int x0 = (SCREEN_W - 6 * FONT_W * 2) / 2;
	const struct font_glyph *four = font_find('4');

	for (int row = 0; row < FONT_H; row++) {
		for (int col = 0; col < FONT_W; col++) {
			bool ink = (four->rows[row] >> (7 - col)) & 1;
			int x = x0 + 4 * FONT_W * 2 + col * 2;
			int y = 15 + row * 2;

			zassert_equal(screen_pixel(&scr, x, y), ink);
			zassert_equal(screen_pixel(&scr, x + 1, y + 1), ink);
		}
	}
	zassert_true(cell_is(1, 0, 'P', true), "title in the bar");
}

ZTEST_SUITE(text_layout, NULL, NULL, NULL, NULL, NULL);
