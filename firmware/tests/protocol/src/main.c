/*
 * The firmware's protocol code against the shared vectors (tests/protocol/vectors.tsv), the same
 * lines core's ProtocolTest checks, plus the failure paths: oversized, damaged and malformed packets.
 */
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <zephyr/ztest.h>

#include "ouver_protocol.h"

static const char vectors_tsv[] = {
#include "vectors.tsv.inc"
	0};

#define MAX_PACKETS 4
#define MAX_PACKET 256

struct vector {
	char name[32];
	size_t packet_size;
	size_t count;
	uint8_t packets[MAX_PACKETS][MAX_PACKET];
	size_t lens[MAX_PACKETS];
	char expect[32];
};

/* The meaning of every "ok" vector, written out in C (core's ProtocolTest has the same table). */
struct meaning {
	const char *name;
	uint8_t id;
	struct ouver_msg msg;
	const char *label;
	const char *lines;
};

static const uint8_t audio_codes[] = {0x21, 0x43};

static const struct meaning meanings[] = {
	{"page_simple", 0, {.type = OUVER_PAGE, .page = {.kind = 0}}, "", "Hello\n"},
	{"page_accented", 5, {.type = OUVER_PAGE, .page = {.kind = 0, .more = true}}, "Ana",
	 "Ol\xc3\xa1 Jo\xc3\xa3o\ncaf\xc3\xa9\n"},
	{"page_notification", 7, {.type = OUVER_PAGE, .page = {.kind = 1}}, "Mail", ""},
	{"page_fragmented", 3, {.type = OUVER_PAGE, .page = {.kind = 0}}, "", "abcdefghijklmnopqrstuvwxyz\n"},
	{"clear", 1, {.type = OUVER_CLEAR}},
	{"mode_detect", 2, {.type = OUVER_MODE, .mode = {.mic = OUVER_MIC_DETECT, .keep_display_on = true}}},
	{"speech_started", 9, {.type = OUVER_SPEECH, .speech_started = true}},
	{"key_t9", 10, {.type = OUVER_KEY, .key = {.source = 0, .code = '5', .action = 1}}},
	{"key_cardkb", 11, {.type = OUVER_KEY, .key = {.source = 1, .code = 0xB4, .action = 2}}},
	{"refused", 12, {.type = OUVER_REFUSED, .refused = {.type = 0x01, .id = 5, .reason = OUVER_WRONG_VERSION}}},
	{"audio", 0,
	 {.type = OUVER_AUDIO,
	  .audio = {.sequence = 258, .predictor = -2, .step_index = 10, .sample_count = 3, .codes = audio_codes,
		    .codes_len = 2}}},
	{"info", 0,
	 {.type = OUVER_INFO,
	  .info = {.kind = 1, .firmware = {1, 2, 3}, .columns = 21, .rows = 4, .width = 128, .height = 64,
		   .features = 0x0B}}},
};

static const struct {
	const char *name;
	enum ouver_reason reason;
} reasons[] = {
	{"WRONG_VERSION", OUVER_WRONG_VERSION}, {"DAMAGED", OUVER_DAMAGED},
	{"TOO_LONG", OUVER_TOO_LONG},           {"UNKNOWN_TYPE", OUVER_UNKNOWN_TYPE},
	{"BAD_PAYLOAD", OUVER_BAD_PAYLOAD},     {"NOT_SUPPORTED", OUVER_NOT_SUPPORTED},
};

static int hex_value(char c)
{
	return c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
}

/* Copies the tab-separated field starting at *p into out and moves *p past the tab. */
static void field(const char **p, const char *end, char *out, size_t cap)
{
	size_t n = 0;

	while (*p < end && **p != '\t') {
		if (n + 1 < cap) {
			out[n++] = **p;
		}
		(*p)++;
	}
	out[n] = '\0';
	if (*p < end) {
		(*p)++;
	}
}

static size_t parse_vectors(struct vector *out, size_t max)
{
	const char *p = vectors_tsv;
	size_t n = 0;

	while (*p != '\0') {
		const char *end = strchr(p, '\n');

		if (end == NULL) {
			end = p + strlen(p);
		}
		if (end > p && *p != '#' && n < max) {
			struct vector *v = &out[n++];
			char size[8];
			static char hex[2 * MAX_PACKETS * MAX_PACKET];

			memset(v, 0, sizeof(*v));
			field(&p, end, v->name, sizeof(v->name));
			field(&p, end, size, sizeof(size));
			field(&p, end, hex, sizeof(hex));
			field(&p, end, v->expect, sizeof(v->expect));
			v->packet_size = (size_t)atoi(size);
			for (const char *h = hex; *h != '\0';) {
				zassert_true(v->count < MAX_PACKETS, "%s: too many packets", v->name);
				size_t len = 0;

				while (*h != '\0' && *h != ' ') {
					int hi = hex_value(h[0]);
					int lo = hex_value(h[1]);

					zassert_true(hi >= 0 && lo >= 0, "%s: bad hex", v->name);
					v->packets[v->count][len++] = (uint8_t)(hi << 4 | lo);
					h += 2;
				}
				v->lens[v->count++] = len;
				while (*h == ' ') {
					h++;
				}
			}
		}
		p = *end == '\n' ? end + 1 : end;
	}
	return n;
}

static struct vector vectors[40];
static size_t vector_count;
static struct ouver_reassembler reasm;

static void *setup(void)
{
	vector_count = parse_vectors(vectors, ARRAY_SIZE(vectors));
	return NULL;
}

static void feed(const struct vector *v, struct ouver_step *step)
{
	ouver_reassembler_reset(&reasm);
	for (size_t i = 0; i < v->count; i++) {
		ouver_reassembler_accept(&reasm, v->packets[i], v->lens[i], step);
		if (i + 1 < v->count && step->kind != OUVER_STEP_PENDING) {
			return; /* refused before the last packet */
		}
	}
}

static const struct meaning *meaning_of(const char *name)
{
	for (size_t i = 0; i < ARRAY_SIZE(meanings); i++) {
		if (strcmp(meanings[i].name, name) == 0) {
			return &meanings[i];
		}
	}
	return NULL;
}

static void assert_same(const char *name, const struct meaning *m, const struct ouver_msg *got)
{
	const struct ouver_msg *want = &m->msg;

	zassert_equal(got->type, want->type, "%s: type", name);
	switch (want->type) {
	case OUVER_PAGE:
		zassert_equal(got->page.kind, want->page.kind, "%s: kind", name);
		zassert_equal(got->page.more, want->page.more, "%s: more", name);
		zassert_equal(got->page.label_len, strlen(m->label), "%s: label length", name);
		zassert_mem_equal(got->page.label, m->label, strlen(m->label), "%s: label", name);
		zassert_equal(got->page.lines_len, strlen(m->lines), "%s: lines length", name);
		zassert_mem_equal(got->page.lines, m->lines, strlen(m->lines), "%s: lines", name);
		break;
	case OUVER_CLEAR:
		break;
	case OUVER_MODE:
		zassert_equal(got->mode.mic, want->mode.mic, "%s", name);
		zassert_equal(got->mode.keep_display_on, want->mode.keep_display_on, "%s", name);
		break;
	case OUVER_SPEECH:
		zassert_equal(got->speech_started, want->speech_started, "%s", name);
		break;
	case OUVER_KEY:
		zassert_mem_equal(&got->key, &want->key, sizeof(want->key), "%s", name);
		break;
	case OUVER_REFUSED:
		zassert_mem_equal(&got->refused, &want->refused, sizeof(want->refused), "%s", name);
		break;
	case OUVER_AUDIO:
		zassert_equal(got->audio.sequence, want->audio.sequence, "%s", name);
		zassert_equal(got->audio.predictor, want->audio.predictor, "%s", name);
		zassert_equal(got->audio.step_index, want->audio.step_index, "%s", name);
		zassert_equal(got->audio.sample_count, want->audio.sample_count, "%s", name);
		zassert_equal(got->audio.codes_len, want->audio.codes_len, "%s", name);
		zassert_mem_equal(got->audio.codes, want->audio.codes, want->audio.codes_len, "%s", name);
		break;
	case OUVER_INFO:
		zassert_mem_equal(&got->info, &want->info, sizeof(want->info), "%s", name);
		break;
	default:
		ztest_test_fail();
	}
}

ZTEST(protocol, test_every_ok_vector_decodes_to_its_meaning_and_encodes_back_byte_for_byte)
{
	size_t ok = 0;

	zassert_true(vector_count >= 20, "only %zu vectors read", vector_count);
	for (size_t i = 0; i < vector_count; i++) {
		const struct vector *v = &vectors[i];

		if (strcmp(v->expect, "ok") != 0) {
			continue;
		}
		const struct meaning *m = meaning_of(v->name);

		zassert_not_null(m, "%s has no meaning in this test", v->name);
		ok++;

		struct ouver_step step;

		feed(v, &step);
		zassert_equal(step.kind, OUVER_STEP_DONE, "%s: not decoded (reason %d)", v->name, step.reason);
		zassert_equal(step.id, m->id, "%s: id", v->name);
		assert_same(v->name, m, &step.msg);

		/* Encode the meaning back and cut it at the vector's packet size. */
		struct ouver_msg msg = m->msg;
		uint8_t payload[OUVER_MAX_PAYLOAD];

		if (msg.type == OUVER_PAGE) {
			msg.page.label = (const uint8_t *)m->label;
			msg.page.label_len = (uint8_t)strlen(m->label);
			msg.page.lines = (const uint8_t *)m->lines;
			msg.page.lines_len = (uint16_t)strlen(m->lines);
		}
		int len = ouver_encode(&msg, payload, sizeof(payload));

		zassert_true(len >= 0, "%s: encode", v->name);
		zassert_equal(ouver_fragment_count((size_t)len, v->packet_size), v->count, "%s: packets", v->name);
		for (size_t k = 0; k < v->count; k++) {
			uint8_t packet[MAX_PACKET];
			int n = ouver_fragment(msg.type, m->id, payload, (size_t)len, v->packet_size, k, packet);

			zassert_equal(n, (int)v->lens[k], "%s: packet %zu length", v->name, k);
			zassert_mem_equal(packet, v->packets[k], v->lens[k], "%s: packet %zu bytes", v->name, k);
		}
	}
	zassert_equal(ok, ARRAY_SIZE(meanings), "every meaning has its vector");
}

ZTEST(protocol, test_every_bad_vector_is_refused_with_its_reason)
{
	size_t bad = 0;

	for (size_t i = 0; i < vector_count; i++) {
		const struct vector *v = &vectors[i];

		if (strncmp(v->expect, "refused:", 8) != 0) {
			continue;
		}
		enum ouver_reason want = OUVER_OK;

		for (size_t r = 0; r < ARRAY_SIZE(reasons); r++) {
			if (strcmp(v->expect + 8, reasons[r].name) == 0) {
				want = reasons[r].reason;
			}
		}
		zassert_not_equal(want, OUVER_OK, "%s: unknown reason %s", v->name, v->expect);
		struct ouver_step step;

		feed(v, &step);
		zassert_equal(step.kind, OUVER_STEP_REFUSED, "%s: not refused", v->name);
		zassert_equal(step.reason, want, "%s: reason %d, want %d", v->name, step.reason, want);
		bad++;
	}
	zassert_true(bad >= 10, "only %zu refused vectors", bad);
}

/* A PAGE of [lines_len] bytes of 'a' lines, cut into packets of [size] bytes and fed in order. */
static struct ouver_step feed_long_page(size_t lines_len, size_t size)
{
	static uint8_t payload[OUVER_MAX_PAYLOAD + 64];
	uint8_t packet[MAX_PACKET];
	struct ouver_step step = {0};
	size_t len = 3 + lines_len;
	size_t piece = size - OUVER_HEADER_SIZE;
	size_t count = (len + piece - 1) / piece;

	payload[0] = 0;
	payload[1] = 0;
	payload[2] = 0;
	for (size_t i = 0; i < lines_len; i++) {
		payload[3 + i] = (i % 20 == 19) ? '\n' : 'a';
	}
	payload[len - 1] = '\n';
	ouver_reassembler_reset(&reasm);
	for (size_t k = 0; k < count; k++) {
		size_t start = k * piece;
		size_t n = len - start < piece ? len - start : piece;

		packet[0] = OUVER_VERSION;
		packet[1] = OUVER_PAGE;
		packet[2] = 42;
		packet[3] = (uint8_t)(k | (k == count - 1 ? OUVER_LAST_FRAGMENT : 0));
		memcpy(packet + OUVER_HEADER_SIZE, payload + start, n);
		ouver_reassembler_accept(&reasm, packet, OUVER_HEADER_SIZE + n, &step);
		if (step.kind == OUVER_STEP_REFUSED) {
			break;
		}
	}
	return step;
}

ZTEST(protocol, test_a_payload_of_1024_bytes_is_accepted_and_one_more_byte_is_too_long)
{
	struct ouver_step ok = feed_long_page(OUVER_MAX_PAYLOAD - 3, 244);
	struct ouver_step over = feed_long_page(OUVER_MAX_PAYLOAD - 2, 244);

	zassert_equal(ok.kind, OUVER_STEP_DONE, "1024 bytes: reason %d", ok.reason);
	zassert_equal(over.kind, OUVER_STEP_REFUSED);
	zassert_equal(over.reason, OUVER_TOO_LONG);
	zassert_equal(over.type, OUVER_PAGE);
	zassert_equal(over.id, 42);
	/* The sender's limit says the same: more than 1024 bytes cannot be cut into packets. */
	zassert_equal(ouver_fragment_count(OUVER_MAX_PAYLOAD + 1, 244), 0);
	zassert_equal(ouver_fragment_count(10, 19), 0, "packets under 20 bytes are not made");
}

ZTEST(protocol, test_a_fragment_of_another_message_drops_the_unfinished_one)
{
	struct ouver_step step;
	const uint8_t first[] = {1, OUVER_PAGE, 7, 0x00, 0, 0, 0, 'a'};
	const uint8_t other_id[] = {1, OUVER_PAGE, 8, 0x81, 'b', '\n'};
	const uint8_t late_last[] = {1, OUVER_PAGE, 7, 0x81, 'b', '\n'};

	ouver_reassembler_reset(&reasm);
	ouver_reassembler_accept(&reasm, first, sizeof(first), &step);
	zassert_equal(step.kind, OUVER_STEP_PENDING);
	ouver_reassembler_accept(&reasm, other_id, sizeof(other_id), &step);
	zassert_equal(step.kind, OUVER_STEP_REFUSED);
	zassert_equal(step.reason, OUVER_DAMAGED);
	/* The dropped message is never finished by a late fragment. */
	ouver_reassembler_accept(&reasm, late_last, sizeof(late_last), &step);
	zassert_equal(step.kind, OUVER_STEP_REFUSED);
	zassert_equal(step.reason, OUVER_DAMAGED);
}

ZTEST(protocol, test_a_reset_link_drops_the_unfinished_message)
{
	struct ouver_step step;
	const uint8_t first[] = {1, OUVER_PAGE, 7, 0x00, 0, 0, 0, 'a'};
	const uint8_t last[] = {1, OUVER_PAGE, 7, 0x81, '\n'};

	ouver_reassembler_reset(&reasm);
	ouver_reassembler_accept(&reasm, first, sizeof(first), &step);
	ouver_reassembler_reset(&reasm); /* the link dropped */
	ouver_reassembler_accept(&reasm, last, sizeof(last), &step);
	zassert_equal(step.kind, OUVER_STEP_REFUSED);
	zassert_equal(step.reason, OUVER_DAMAGED);
}

ZTEST(protocol, test_strict_utf8)
{
	static const struct {
		const char *bytes;
		bool valid;
	} cases[] = {
		{"caf\xc3\xa9", true},   {"\xe2\x82\xac", true},       {"\xf0\x9f\x98\x80", true},
		{"\xc3", false},         {"\xc0\x80", false},          {"\xe0\x80\xaf", false},
		{"\xed\xa0\x80", false}, {"\xf4\x90\x80\x80", false},  {"\x80", false},
		{"\xff", false},         {"a\xc3\x28", false},
	};

	for (size_t i = 0; i < ARRAY_SIZE(cases); i++) {
		zassert_equal(ouver_utf8_valid((const uint8_t *)cases[i].bytes, strlen(cases[i].bytes)),
			      cases[i].valid, "case %zu", i);
	}
}

ZTEST(protocol, test_a_control_byte_in_a_line_or_label_is_refused)
{
	struct ouver_msg msg;
	const uint8_t tab_in_line[] = {0, 0, 0, 'a', '\t', 'b', '\n'};
	const uint8_t newline_in_label[] = {0, 0, 2, 'a', '\n', 'b', '\n'};
	const uint8_t kind_out_of_range[] = {4, 0, 0, 'a', '\n'};

	zassert_equal(ouver_decode(OUVER_PAGE, tab_in_line, sizeof(tab_in_line), &msg), OUVER_BAD_PAYLOAD);
	zassert_equal(ouver_decode(OUVER_PAGE, newline_in_label, sizeof(newline_in_label), &msg), OUVER_BAD_PAYLOAD);
	zassert_equal(ouver_decode(OUVER_PAGE, kind_out_of_range, sizeof(kind_out_of_range), &msg),
		      OUVER_BAD_PAYLOAD);
}

ZTEST(protocol, test_random_packets_never_crash_and_always_get_an_answer)
{
	uint8_t packet[64];
	struct ouver_step step;
	uint32_t seed = 12345;

	ouver_reassembler_reset(&reasm);
	for (int round = 0; round < 20000; round++) {
		size_t len = 0;

		seed = seed * 1103515245u + 12345u;
		len = (seed >> 16) % sizeof(packet);
		for (size_t i = 0; i < len; i++) {
			seed = seed * 1103515245u + 12345u;
			packet[i] = (uint8_t)(seed >> 16);
		}
		if (len > 0 && (round & 1)) {
			packet[0] = OUVER_VERSION; /* half the packets get past the version check */
		}
		ouver_reassembler_accept(&reasm, packet, len, &step);
		zassert_true(step.kind == OUVER_STEP_PENDING || step.kind == OUVER_STEP_DONE ||
			     (step.kind == OUVER_STEP_REFUSED && step.reason >= OUVER_WRONG_VERSION &&
			      step.reason <= OUVER_NOT_SUPPORTED));
	}
}

ZTEST_SUITE(protocol, NULL, setup, NULL, NULL, NULL);
