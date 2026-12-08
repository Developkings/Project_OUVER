/*
 * IMA ADPCM (Intel/DVI) in the block layout of docs/protocol.md 6.3: the first sample is sent whole
 * as the predictor, every later sample as a 4-bit code, two per byte, low nibble first. Each block
 * decodes on its own. The app's coder (core ImaAdpcm.kt) passes the same shared vectors
 * (tests/adpcm/vectors.tsv). Plain C, no kernel calls.
 */
#ifndef OUVER_IMA_ADPCM_H_
#define OUVER_IMA_ADPCM_H_

#include <stddef.h>
#include <stdint.h>

#define IMA_MAX_STEP_INDEX 88

/*
 * Encodes [count] samples (at least one) from step index [*step_index]: [*predictor] gets the first
 * sample, [codes] the other count - 1 as (count) / 2 bytes, and [*step_index] the index to start the
 * next block from. Returns the number of code bytes, or -1 for a bad argument.
 */
int ima_encode(const int16_t *samples, size_t count, uint8_t *step_index, int16_t *predictor, uint8_t *codes);

/*
 * Decodes a block into [out] (sample_count + 1 samples, the predictor first). [codes] holds at least
 * (sample_count + 1) / 2 bytes. Returns 0, or -1 for a step index out of range.
 */
int ima_decode(int16_t predictor, uint8_t step_index, const uint8_t *codes, size_t sample_count, int16_t *out);

#endif /* OUVER_IMA_ADPCM_H_ */
