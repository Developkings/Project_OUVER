/*
 * Ouver device protocol, version 1: see ouver_protocol.h and docs/protocol.md.
 * Mirrors core/.../protocol/MessageCodec.kt and Packets.kt rule for rule, so a packet the app
 * refuses is refused here for the same reason.
 */
#include "ouver_protocol.h"

#include <string.h>

static uint16_t u16(const uint8_t *p)
{
	return (uint16_t)(p[0] | (p[1] << 8));
}

static void put_u16(uint8_t *p, uint16_t v)
{
	p[0] = (uint8_t)(v & 0xFF);
	p[1] = (uint8_t)(v >> 8);
}

bool ouver_utf8_valid(const uint8_t *s, size_t len)
{
	size_t i = 0;

	while (i < len) {
		uint8_t b = s[i];
		size_t extra;
		uint32_t cp;
		uint32_t min;

		if (b < 0x80) {
			i++;
			continue;
		} else if ((b & 0xE0) == 0xC0) {
			extra = 1;
			cp = b & 0x1F;
			min = 0x80;
		} else if ((b & 0xF0) == 0xE0) {
			extra = 2;
			cp = b & 0x0F;
			min = 0x800;
		} else if ((b & 0xF8) == 0xF0) {
			extra = 3;
			cp = b & 0x07;
			min = 0x10000;
		} else {
			return false;
		}
		if (len - i <= extra) {
			return false; /* a character cut off at the end */
		}
		for (size_t k = 1; k <= extra; k++) {
			if ((s[i + k] & 0xC0) != 0x80) {
				return false;
			}
			cp = (cp << 6) | (s[i + k] & 0x3F);
		}
		if (cp < min || cp > 0x10FFFF || (cp >= 0xD800 && cp <= 0xDFFF)) {
			return false;
		}
		i += extra + 1;
	}
	return true;
}

static bool has_control(const uint8_t *s, size_t len, bool newline_ok)
{
	for (size_t i = 0; i < len; i++) {
		if (s[i] < 0x20 && !(newline_ok && s[i] == '\n')) {
			return true;
		}
	}
	return false;
}

static enum ouver_reason decode_page(const uint8_t *p, size_t len, struct ouver_page *page)
{
	if (len < 3 || p[0] > OUVER_PAGE_STATUS) {
		return OUVER_BAD_PAYLOAD;
	}
	uint8_t label_len = p[2];

	if (label_len > OUVER_MAX_LABEL_BYTES || 3U + label_len > len) {
		return OUVER_BAD_PAYLOAD;
	}
	const uint8_t *label = p + 3;
	const uint8_t *lines = label + label_len;
	size_t lines_len = len - 3 - label_len;

	if (!ouver_utf8_valid(label, label_len) || !ouver_utf8_valid(lines, lines_len)) {
		return OUVER_BAD_PAYLOAD;
	}
	/* Every line ends with a newline, so the text is empty or ends with one. */
	if (lines_len > 0 && lines[lines_len - 1] != '\n') {
		return OUVER_BAD_PAYLOAD;
	}
	if (has_control(label, label_len, false) || has_control(lines, lines_len, true)) {
		return OUVER_BAD_PAYLOAD;
	}
	page->kind = p[0];
	page->more = (p[1] & 1) != 0;
	page->label = label;
	page->label_len = label_len;
	page->lines = lines;
	page->lines_len = (uint16_t)lines_len;
	return OUVER_OK;
}

static enum ouver_reason decode_audio(const uint8_t *p, size_t len, struct ouver_audio *a)
{
	if (len < OUVER_AUDIO_HEADER || p[2] != OUVER_AUDIO_CODEC_IMA) {
		return OUVER_BAD_PAYLOAD;
	}
	uint16_t count = u16(p + 6);

	if (p[5] > OUVER_AUDIO_MAX_STEP || len != OUVER_AUDIO_HEADER + ((size_t)count + 1) / 2) {
		return OUVER_BAD_PAYLOAD;
	}
	a->sequence = u16(p);
	a->predictor = (int16_t)u16(p + 3);
	a->step_index = p[5];
	a->sample_count = count;
	a->codes = p + OUVER_AUDIO_HEADER;
	a->codes_len = (uint16_t)(len - OUVER_AUDIO_HEADER);
	return OUVER_OK;
}

enum ouver_reason ouver_decode(uint8_t type, const uint8_t *p, size_t len, struct ouver_msg *out)
{
	memset(out, 0, sizeof(*out));
	out->type = type;

	switch (type) {
	case OUVER_PAGE:
		return decode_page(p, len, &out->page);
	case OUVER_CLEAR:
		return OUVER_OK;
	case OUVER_MODE:
		if (len < 2 || p[0] > OUVER_MIC_STREAM) {
			return OUVER_BAD_PAYLOAD;
		}
		out->mode.mic = p[0];
		out->mode.keep_display_on = (p[1] & 1) != 0;
		return OUVER_OK;
	case OUVER_SPEECH:
		if (len < 1 || p[0] > 1) {
			return OUVER_BAD_PAYLOAD;
		}
		out->speech_started = p[0] == 1;
		return OUVER_OK;
	case OUVER_KEY:
		if (len < 3 || p[0] > 1 || p[2] > 3) {
			return OUVER_BAD_PAYLOAD;
		}
		out->key = (struct ouver_key){.source = p[0], .code = p[1], .action = p[2]};
		return OUVER_OK;
	case OUVER_REFUSED:
		if (len < 3 || p[2] < OUVER_WRONG_VERSION || p[2] > OUVER_NOT_SUPPORTED) {
			return OUVER_BAD_PAYLOAD;
		}
		out->refused = (struct ouver_refused){.type = p[0], .id = p[1], .reason = p[2]};
		return OUVER_OK;
	case OUVER_AUDIO:
		return decode_audio(p, len, &out->audio);
	case OUVER_INFO:
		if (len < 11 || p[0] < OUVER_KIND_DISPLAY || p[0] > OUVER_KIND_CARDKB) {
			return OUVER_BAD_PAYLOAD;
		}
		out->info = (struct ouver_info){
			.kind = p[0],
			.firmware = {p[1], p[2], p[3]},
			.columns = p[4],
			.rows = p[5],
			.width = u16(p + 6),
			.height = u16(p + 8),
			.features = p[10],
		};
		return OUVER_OK;
	default:
		return OUVER_UNKNOWN_TYPE;
	}
}

static int put(uint8_t *buf, size_t cap, const uint8_t *src, size_t n)
{
	if (n > cap || n > OUVER_MAX_PAYLOAD) {
		return -1;
	}
	memcpy(buf, src, n);
	return (int)n;
}

int ouver_encode(const struct ouver_msg *m, uint8_t *buf, size_t cap)
{
	uint8_t t[OUVER_AUDIO_HEADER + 11];

	switch (m->type) {
	case OUVER_PAGE: {
		const struct ouver_page *pg = &m->page;
		size_t n = 3U + pg->label_len + pg->lines_len;

		if (pg->label_len > OUVER_MAX_LABEL_BYTES || n > cap || n > OUVER_MAX_PAYLOAD) {
			return -1;
		}
		buf[0] = pg->kind;
		buf[1] = pg->more ? 1 : 0;
		buf[2] = pg->label_len;
		memcpy(buf + 3, pg->label, pg->label_len);
		memcpy(buf + 3 + pg->label_len, pg->lines, pg->lines_len);
		return (int)n;
	}
	case OUVER_CLEAR:
		return 0;
	case OUVER_MODE:
		t[0] = m->mode.mic;
		t[1] = m->mode.keep_display_on ? 1 : 0;
		return put(buf, cap, t, 2);
	case OUVER_SPEECH:
		t[0] = m->speech_started ? 1 : 0;
		return put(buf, cap, t, 1);
	case OUVER_KEY:
		t[0] = m->key.source;
		t[1] = m->key.code;
		t[2] = m->key.action;
		return put(buf, cap, t, 3);
	case OUVER_REFUSED:
		t[0] = m->refused.type;
		t[1] = m->refused.id;
		t[2] = m->refused.reason;
		return put(buf, cap, t, 3);
	case OUVER_AUDIO: {
		const struct ouver_audio *a = &m->audio;
		size_t n = OUVER_AUDIO_HEADER + (size_t)a->codes_len;

		if (a->step_index > OUVER_AUDIO_MAX_STEP || a->codes_len != ((size_t)a->sample_count + 1) / 2 ||
		    n > cap || n > OUVER_MAX_PAYLOAD) {
			return -1;
		}
		put_u16(buf, a->sequence);
		buf[2] = OUVER_AUDIO_CODEC_IMA;
		put_u16(buf + 3, (uint16_t)a->predictor);
		buf[5] = a->step_index;
		put_u16(buf + 6, a->sample_count);
		memcpy(buf + OUVER_AUDIO_HEADER, a->codes, a->codes_len);
		return (int)n;
	}
	case OUVER_INFO: {
		const struct ouver_info *i = &m->info;

		t[0] = i->kind;
		memcpy(t + 1, i->firmware, 3);
		t[4] = i->columns;
		t[5] = i->rows;
		put_u16(t + 6, i->width);
		put_u16(t + 8, i->height);
		t[10] = i->features;
		return put(buf, cap, t, 11);
	}
	default:
		return -1;
	}
}

size_t ouver_fragment_count(size_t len, size_t packet_size)
{
	if (packet_size < OUVER_MIN_PACKET || len > OUVER_MAX_PAYLOAD) {
		return 0;
	}
	size_t piece = packet_size - OUVER_HEADER_SIZE;
	size_t count = len == 0 ? 1 : (len + piece - 1) / piece;

	return count <= OUVER_MAX_FRAGMENTS ? count : 0;
}

int ouver_fragment(uint8_t type, uint8_t id, const uint8_t *payload, size_t len, size_t packet_size,
		   size_t index, uint8_t *out)
{
	size_t count = ouver_fragment_count(len, packet_size);

	if (index >= count) {
		return -1;
	}
	size_t piece = packet_size - OUVER_HEADER_SIZE;
	size_t start = index * piece;
	size_t n = len - start < piece ? len - start : piece;

	out[0] = OUVER_VERSION;
	out[1] = type;
	out[2] = id;
	out[3] = (uint8_t)(index | (index == count - 1 ? OUVER_LAST_FRAGMENT : 0));
	if (n > 0) {
		memcpy(out + OUVER_HEADER_SIZE, payload + start, n);
	}
	return (int)(OUVER_HEADER_SIZE + n);
}

void ouver_reassembler_reset(struct ouver_reassembler *r)
{
	r->type = -1;
	r->id = -1;
	r->next_index = 0;
	r->len = 0;
}

static void refuse(struct ouver_reassembler *r, struct ouver_step *s, uint8_t type, uint8_t id,
		   enum ouver_reason reason)
{
	ouver_reassembler_reset(r);
	s->kind = OUVER_STEP_REFUSED;
	s->type = type;
	s->id = id;
	s->reason = reason;
}

void ouver_reassembler_accept(struct ouver_reassembler *r, const uint8_t *pkt, size_t len,
			      struct ouver_step *s)
{
	memset(s, 0, sizeof(*s));
	if (len < OUVER_HEADER_SIZE) {
		refuse(r, s, 0, 0, OUVER_DAMAGED);
		return;
	}
	uint8_t type = pkt[1];
	uint8_t id = pkt[2];
	uint8_t index = pkt[3] & 0x7F;
	bool last = (pkt[3] & OUVER_LAST_FRAGMENT) != 0;
	size_t piece = len - OUVER_HEADER_SIZE;

	/* A packet of another version is refused whole and never read further (section 4). */
	if (pkt[0] != OUVER_VERSION) {
		refuse(r, s, type, id, OUVER_WRONG_VERSION);
		return;
	}
	if (index == 0) {
		ouver_reassembler_reset(r);
		r->type = type;
		r->id = id;
	} else if (type != r->type || id != r->id || index != r->next_index) {
		refuse(r, s, type, id, OUVER_DAMAGED);
		return;
	}
	if ((size_t)r->len + piece > OUVER_MAX_PAYLOAD) {
		refuse(r, s, type, id, OUVER_TOO_LONG);
		return;
	}
	memcpy(r->buf + r->len, pkt + OUVER_HEADER_SIZE, piece);
	r->len += (uint16_t)piece;
	r->next_index = index + 1;
	s->type = type;
	s->id = id;
	if (!last) {
		s->kind = OUVER_STEP_PENDING;
		return;
	}
	enum ouver_reason reason = ouver_decode(type, r->buf, r->len, &s->msg);

	/* The message's text still points into buf; only the open-message state is cleared. */
	r->type = -1;
	r->id = -1;
	r->next_index = 0;
	r->len = 0;
	s->kind = reason == OUVER_OK ? OUVER_STEP_DONE : OUVER_STEP_REFUSED;
	s->reason = reason;
}
