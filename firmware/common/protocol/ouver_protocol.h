/*
 * Ouver device protocol, version 1 (docs/protocol.md): message payloads and packet reassembly.
 * Plain C with no Zephyr or Bluetooth calls, so the same code runs on the board and in the
 * native_sim tests. The app's Kotlin version is core/.../protocol/; both pass the shared vectors in
 * tests/protocol/vectors.tsv.
 */
#ifndef OUVER_PROTOCOL_H_
#define OUVER_PROTOCOL_H_

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define OUVER_VERSION 1
#define OUVER_HEADER_SIZE 4
#define OUVER_MAX_PAYLOAD 1024
#define OUVER_MAX_LABEL_BYTES 32
#define OUVER_MAX_FRAGMENTS 128
#define OUVER_MIN_PACKET 20
#define OUVER_LAST_FRAGMENT 0x80
#define OUVER_AUDIO_HEADER 8
#define OUVER_AUDIO_MAX_STEP 88
#define OUVER_AUDIO_CODEC_IMA 1

enum ouver_type {
	OUVER_PAGE = 0x01,
	OUVER_CLEAR = 0x02,
	OUVER_MODE = 0x03,
	OUVER_SPEECH = 0x81,
	OUVER_KEY = 0x82,
	OUVER_REFUSED = 0x83,
	OUVER_AUDIO = 0x90,
	OUVER_INFO = 0xA0,
};

/* Section 6.5. 0 is not on the wire: it means "accepted". */
enum ouver_reason {
	OUVER_OK = 0,
	OUVER_WRONG_VERSION = 1,
	OUVER_DAMAGED = 2,
	OUVER_TOO_LONG = 3,
	OUVER_UNKNOWN_TYPE = 4,
	OUVER_BAD_PAYLOAD = 5,
	OUVER_NOT_SUPPORTED = 6,
};

enum ouver_page_kind { OUVER_PAGE_CAPTION, OUVER_PAGE_NOTIFICATION, OUVER_PAGE_CANDIDATES, OUVER_PAGE_STATUS };
enum ouver_mic { OUVER_MIC_OFF, OUVER_MIC_DETECT, OUVER_MIC_STREAM };
enum ouver_device_kind { OUVER_KIND_DISPLAY = 1, OUVER_KIND_T9 = 2, OUVER_KIND_CARDKB = 3 };

#define OUVER_FEATURE_DISPLAY 0x01
#define OUVER_FEATURE_MICROPHONE 0x02
#define OUVER_FEATURE_KEYS 0x04
#define OUVER_FEATURE_AUDIO_STREAM 0x08

/* Text fields point into the decoded payload; they are valid UTF-8 and hold no control bytes. */
struct ouver_page {
	uint8_t kind;
	bool more;
	const uint8_t *label;
	uint8_t label_len;
	const uint8_t *lines; /* each line ends with 0x0A */
	uint16_t lines_len;
};

struct ouver_mode {
	uint8_t mic;
	bool keep_display_on;
};

struct ouver_key {
	uint8_t source;
	uint8_t code;
	uint8_t action;
};

struct ouver_refused {
	uint8_t type;
	uint8_t id;
	uint8_t reason;
};

struct ouver_audio {
	uint16_t sequence;
	int16_t predictor;
	uint8_t step_index;
	uint16_t sample_count;
	const uint8_t *codes;
	uint16_t codes_len;
};

struct ouver_info {
	uint8_t kind;
	uint8_t firmware[3];
	uint8_t columns;
	uint8_t rows;
	uint16_t width;
	uint16_t height;
	uint8_t features;
};

struct ouver_msg {
	uint8_t type;
	union {
		struct ouver_page page;
		struct ouver_mode mode;
		bool speech_started;
		struct ouver_key key;
		struct ouver_refused refused;
		struct ouver_audio audio;
		struct ouver_info info;
	};
};

/* True when [len] bytes at [s] are valid UTF-8 (no overlong forms, surrogates or values past U+10FFFF). */
bool ouver_utf8_valid(const uint8_t *s, size_t len);

/* Decodes a whole payload of message [type]. Returns OUVER_OK or the refusal reason. */
enum ouver_reason ouver_decode(uint8_t type, const uint8_t *payload, size_t len, struct ouver_msg *out);

/* Writes the payload of [msg] into [buf]. Returns its length, or -1 when it does not fit or a field is out of range. */
int ouver_encode(const struct ouver_msg *msg, uint8_t *buf, size_t cap);

/* Number of packets a payload of [len] bytes needs at [packet_size]; 0 when it cannot be sent. */
size_t ouver_fragment_count(size_t len, size_t packet_size);

/*
 * Writes packet [index] of a message (header plus its piece of [payload]) into [out], which holds
 * at least [packet_size] bytes. Returns the packet length, or -1 for an index past the last one.
 */
int ouver_fragment(uint8_t type, uint8_t id, const uint8_t *payload, size_t len, size_t packet_size,
		   size_t index, uint8_t *out);

enum ouver_step_kind { OUVER_STEP_PENDING, OUVER_STEP_DONE, OUVER_STEP_REFUSED };

struct ouver_step {
	enum ouver_step_kind kind;
	uint8_t type; /* 0 when the packet was shorter than its header */
	uint8_t id;
	enum ouver_reason reason;
	struct ouver_msg msg; /* for DONE; points into the reassembler's buffer until its next packet */
};

/* Collects one sender's fragments (section 4). Feed packets in arrival order from one thread. */
struct ouver_reassembler {
	int type; /* -1: no message open */
	int id;
	uint8_t next_index;
	uint16_t len;
	uint8_t buf[OUVER_MAX_PAYLOAD];
};

void ouver_reassembler_reset(struct ouver_reassembler *r);
void ouver_reassembler_accept(struct ouver_reassembler *r, const uint8_t *packet, size_t len,
			      struct ouver_step *step);

#endif /* OUVER_PROTOCOL_H_ */
