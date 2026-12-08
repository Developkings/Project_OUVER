/*
 * Text layout of the 128x64 display into a 1-bit framebuffer. No hardware calls, so the native_sim
 * tests check the exact pixels. The framebuffer uses the SSD1306/SH1106 page layout: byte
 * x + (y / 8) * 128 holds 8 pixels of column x, bit (y % 8) being row y.
 *
 * The device never wraps (docs/protocol.md, 5.1): the app sends lines that fit SCREEN_COLUMNS by
 * SCREEN_ROWS. A longer line is cut at the last whole character, extra lines are not shown.
 */
#ifndef OUVER_SCREEN_H_
#define OUVER_SCREEN_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#include "ouver_protocol.h"

#define SCREEN_W 128
#define SCREEN_H 64
#define SCREEN_FB_SIZE (SCREEN_W * SCREEN_H / 8)
#define SCREEN_COLUMNS 21 /* 21 x 6 px = 126 px */
#define SCREEN_ROWS 4
#define SCREEN_LINE_PITCH 13
#define SCREEN_LABEL_H 12

struct screen {
	uint8_t fb[SCREEN_FB_SIZE];
};

/* Decodes one character of valid UTF-8 at [s]. Returns the bytes it used (0 at the end). */
size_t utf8_next(const uint8_t *s, size_t len, uint32_t *cp);

void screen_clear(struct screen *scr);
bool screen_pixel(const struct screen *scr, int x, int y);

/*
 * Draws UTF-8 text with its top-left corner at (x, y), at most [max_cols] characters, each pixel
 * [scale] times larger. Combining accents (U+0300 to U+036F) take no cell and are skipped; a
 * character the font lacks shows as the replacement glyph. Returns the characters drawn.
 */
int screen_text(struct screen *scr, int x, int y, const uint8_t *s, size_t len, int max_cols, int scale,
		bool inverse);

/* Lays out a PAGE: the label in an inverted bar at the top, then up to SCREEN_ROWS lines. */
void screen_page(struct screen *scr, const struct ouver_page *page);

/* The pairing screen: a title, the 6-digit passkey in large digits, and a hint. */
void screen_passkey(struct screen *scr, uint32_t passkey);

/* A status screen: a title in the label bar and up to SCREEN_ROWS lines of plain text. */
void screen_message(struct screen *scr, const char *title, const char *const *lines, size_t count);

#endif /* OUVER_SCREEN_H_ */
