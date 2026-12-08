/* Text layout of the 128x64 display: see screen.h. */
#include "screen.h"

#include <string.h>

#include "font.h"
#include "ui_text.h"

const struct font_glyph *font_find(uint32_t cp)
{
	size_t lo = 0;
	size_t hi = font_6x12_count;

	while (lo < hi) {
		size_t mid = lo + (hi - lo) / 2;
		uint16_t at = font_6x12_glyphs[mid].cp;

		if (at == cp) {
			return &font_6x12_glyphs[mid];
		}
		if (at < cp) {
			lo = mid + 1;
		} else {
			hi = mid;
		}
	}
	return NULL;
}

size_t utf8_next(const uint8_t *s, size_t len, uint32_t *cp)
{
	if (len == 0) {
		return 0;
	}
	uint8_t b = s[0];
	size_t n = b < 0x80 ? 1 : (b & 0xE0) == 0xC0 ? 2 : (b & 0xF0) == 0xE0 ? 3 : 4;

	if (n > len) {
		/* Never happens for text the protocol accepted; stop instead of reading past the end. */
		*cp = FONT_REPLACEMENT;
		return len;
	}
	uint32_t v = n == 1 ? b : n == 2 ? (b & 0x1F) : n == 3 ? (b & 0x0F) : (b & 0x07);

	for (size_t k = 1; k < n; k++) {
		v = (v << 6) | (s[k] & 0x3F);
	}
	*cp = v;
	return n;
}

static void set_pixel(struct screen *scr, int x, int y, bool on)
{
	if (x < 0 || y < 0 || x >= SCREEN_W || y >= SCREEN_H) {
		return;
	}
	uint8_t *byte = &scr->fb[x + (y / 8) * SCREEN_W];
	uint8_t bit = (uint8_t)(1U << (y % 8));

	*byte = on ? (*byte | bit) : (*byte & ~bit);
}

bool screen_pixel(const struct screen *scr, int x, int y)
{
	if (x < 0 || y < 0 || x >= SCREEN_W || y >= SCREEN_H) {
		return false;
	}
	return (scr->fb[x + (y / 8) * SCREEN_W] >> (y % 8)) & 1;
}

void screen_clear(struct screen *scr)
{
	memset(scr->fb, 0, sizeof(scr->fb));
}

static void fill(struct screen *scr, int x0, int y0, int w, int h, bool on)
{
	for (int y = y0; y < y0 + h; y++) {
		for (int x = x0; x < x0 + w; x++) {
			set_pixel(scr, x, y, on);
		}
	}
}

static void draw_glyph(struct screen *scr, int x, int y, const struct font_glyph *g, int scale, bool inverse)
{
	for (int row = 0; row < FONT_H; row++) {
		for (int col = 0; col < FONT_W; col++) {
			bool ink = (g->rows[row] >> (7 - col)) & 1;

			fill(scr, x + col * scale, y + row * scale, scale, scale, ink != inverse);
		}
	}
}

static bool is_combining(uint32_t cp)
{
	return cp >= 0x0300 && cp <= 0x036F;
}

int screen_text(struct screen *scr, int x, int y, const uint8_t *s, size_t len, int max_cols, int scale,
		bool inverse)
{
	int cols = 0;
	size_t i = 0;

	while (i < len && cols < max_cols) {
		uint32_t cp;
		size_t n = utf8_next(s + i, len - i, &cp);

		i += n;
		if (is_combining(cp)) {
			continue;
		}
		const struct font_glyph *g = font_find(cp);

		if (g == NULL) {
			g = font_find(FONT_REPLACEMENT);
		}
		draw_glyph(scr, x + cols * FONT_W * scale, y, g, scale, inverse);
		cols++;
	}
	return cols;
}

static void label_bar(struct screen *scr, const uint8_t *label, size_t len)
{
	fill(scr, 0, 0, SCREEN_W, SCREEN_LABEL_H, true);
	screen_text(scr, 1, 0, label, len, SCREEN_COLUMNS, 1, true);
}

/* Draws newline-ended lines below the label row, or from the top when there is no label. */
static void body_lines(struct screen *scr, const uint8_t *text, size_t len, bool has_label)
{
	int top = has_label ? SCREEN_LABEL_H + 1 : (SCREEN_H - SCREEN_ROWS * SCREEN_LINE_PITCH) / 2;
	size_t start = 0;

	for (int row = 0; row < SCREEN_ROWS && start < len; row++) {
		size_t end = start;

		while (end < len && text[end] != '\n') {
			end++;
		}
		screen_text(scr, 1, top + row * SCREEN_LINE_PITCH, text + start, end - start, SCREEN_COLUMNS, 1,
			    false);
		start = end + 1;
	}
}

void screen_page(struct screen *scr, const struct ouver_page *page)
{
	screen_clear(scr);
	if (page->label_len > 0) {
		label_bar(scr, page->label, page->label_len);
	}
	body_lines(scr, page->lines, page->lines_len, page->label_len > 0);
}

void screen_passkey(struct screen *scr, uint32_t passkey)
{
	char digits[7];

	for (int i = 5; i >= 0; i--) {
		digits[i] = (char)('0' + passkey % 10);
		passkey /= 10;
	}
	digits[6] = '\0';
	screen_clear(scr);
	label_bar(scr, (const uint8_t *)STR_PAIR_TITLE, strlen(STR_PAIR_TITLE));
	/* 6 digits at twice the size: 72 px wide, centred. */
	screen_text(scr, (SCREEN_W - 6 * FONT_W * 2) / 2, 15, (const uint8_t *)digits, 6, 6, 2, false);
	screen_text(scr, 1, SCREEN_H - FONT_H, (const uint8_t *)STR_PAIR_HINT, strlen(STR_PAIR_HINT),
		    SCREEN_COLUMNS, 1, false);
}

void screen_message(struct screen *scr, const char *title, const char *const *lines, size_t count)
{
	screen_clear(scr);
	label_bar(scr, (const uint8_t *)title, strlen(title));
	for (size_t i = 0; i < count && i < SCREEN_ROWS; i++) {
		screen_text(scr, 1, SCREEN_LABEL_H + 1 + (int)i * SCREEN_LINE_PITCH, (const uint8_t *)lines[i],
			    strlen(lines[i]), SCREEN_COLUMNS, 1, false);
	}
}
