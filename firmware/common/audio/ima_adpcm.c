/* IMA ADPCM block coder: see ima_adpcm.h. */
#include "ima_adpcm.h"

static const int8_t index_table[16] = {-1, -1, -1, -1, 2, 4, 6, 8, -1, -1, -1, -1, 2, 4, 6, 8};

static const int16_t step_table[89] = {
	7,     8,     9,     10,    11,    12,    13,    14,    16,    17,    19,    21,    23,    25,    28,
	31,    34,    37,    41,    45,    50,    55,    60,    66,    73,    80,    88,    97,    107,   118,
	130,   143,   157,   173,   190,   209,   230,   253,   279,   307,   337,   371,   408,   449,   494,
	544,   598,   658,   724,   796,   876,   963,   1060,  1166,  1282,  1411,  1552,  1707,  1878,  2066,
	2272,  2499,  2749,  3024,  3327,  3660,  4026,  4428,  4871,  5358,  5894,  6484,  7132,  7845,  8630,
	9493,  10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794, 32767,
};

static int32_t clamp16(int32_t v)
{
	return v > INT16_MAX ? INT16_MAX : (v < INT16_MIN ? INT16_MIN : v);
}

static int next_index(int index, int code)
{
	index += index_table[code];
	return index < 0 ? 0 : (index > IMA_MAX_STEP_INDEX ? IMA_MAX_STEP_INDEX : index);
}

int ima_encode(const int16_t *samples, size_t count, uint8_t *step_index, int16_t *predictor, uint8_t *codes)
{
	if (count == 0 || *step_index > IMA_MAX_STEP_INDEX) {
		return -1;
	}
	int32_t predicted = samples[0];
	int index = *step_index;

	*predictor = samples[0];
	for (size_t i = 0; i + 1 < count; i++) {
		int32_t step = step_table[index];
		int32_t diff = (int32_t)samples[i + 1] - predicted;
		int sign = diff < 0 ? 8 : 0;
		int code = 0;
		int32_t change = step >> 3;

		if (sign) {
			diff = -diff;
		}
		if (diff >= step) {
			code = 4;
			diff -= step;
			change += step;
		}
		step >>= 1;
		if (diff >= step) {
			code |= 2;
			diff -= step;
			change += step;
		}
		step >>= 1;
		if (diff >= step) {
			code |= 1;
			change += step;
		}
		predicted = clamp16(sign ? predicted - change : predicted + change);
		code |= sign;
		index = next_index(index, code);
		if (i % 2 == 0) {
			codes[i / 2] = (uint8_t)code;
		} else {
			codes[i / 2] |= (uint8_t)(code << 4);
		}
	}
	*step_index = (uint8_t)index;
	return (int)(count / 2);
}

int ima_decode(int16_t predictor, uint8_t step_index, const uint8_t *codes, size_t sample_count, int16_t *out)
{
	if (step_index > IMA_MAX_STEP_INDEX) {
		return -1;
	}
	int32_t predicted = predictor;
	int index = step_index;

	out[0] = predictor;
	for (size_t i = 0; i < sample_count; i++) {
		int code = (i % 2 == 0) ? (codes[i / 2] & 0x0F) : (codes[i / 2] >> 4);
		int32_t step = step_table[index];
		int32_t change = step >> 3;

		index = next_index(index, code);
		if (code & 4) {
			change += step;
		}
		if (code & 2) {
			change += step >> 1;
		}
		if (code & 1) {
			change += step >> 2;
		}
		predicted = clamp16((code & 8) ? predicted - change : predicted + change);
		out[i + 1] = (int16_t)predicted;
	}
	return 0;
}
