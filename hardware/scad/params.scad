// Ouver printed parts: every size in one place. Units are millimetres.
// Bought-part sizes come from the datasheets listed in docs/research.md ("M10 printed parts").
// Where a datasheet gives none, the value is marked "measure in H1". Change a value here when a
// bought part differs, then re-run the scripts (hardware/README.md).

// ---------------------------------------------------------------- print
fit = 0.25;          // clearance per side between a printed wall and a bought part
fit_slide = 0.3;     // clearance per side between two printed parts that slide or turn
wall = 1.8;          // shell wall (4 lines of a 0.45 mm extrusion)
$fn = 40;

// ---------------------------------------------------------------- batteries
// [thickness, width, length] including the protection board. The six-digit name is the
// thickness (tenths of a mm), width and length (mm). 503035: PKCELL datasheet max 5.1 × 30.1 ×
// 35.1, Adafruit 1578 page 4.75 × 29 × 36; the larger of each is used, plus 0.1.
// Default for every housing (user, 2026-12-08): 503035, 500 mAh.
// 402030 and 603450 are the other sizes the parameter test sweeps (nominal + 0.2).
bat_503035 = [5.2, 30.2, 36.2];
bat_402030 = [4.2, 20.2, 30.2];
bat_603450 = [6.2, 34.2, 50.2];
display_battery = bat_503035;
keyboard_battery = bat_503035;
bat_lead_room = 6;   // at the lead end: bent leads, and the lid screws in the corners

// ---------------------------------------------------------------- XIAO nRF52840 (Sense and plain)
// Seeed KiCad project and 3D model v1.1: all parts on the top side, only pads underneath.
xiao_w = 17.8;
xiao_l = 21.0;
xiao_t = 1.25;       // PCB
xiao_top = 3.3;      // USB-C shell top above the PCB top (3.21)
xiao_bot = 1.2;      // pads and the soldered battery and wire joints under the PCB
xiao_usb_w = 9.0;    // USB-C shell 8.94 wide, 7.3 long
xiao_usb_l = 7.3;
xiao_usb_over = 1.55;// shell overhang past the board edge (1.53)
usb_plug_w = 12.5;   // opening for a USB-C cable's overmould
usb_plug_h = 7.0;
mic_from_far = 1.5;  // Sense microphone centre: from the short edge opposite the USB-C
mic_from_side = [4.32, 13.46]; // and from the long edges (which edge: measure in H1)

// ---------------------------------------------------------------- 1.3 inch 128×64 I2C OLED (SH1106)
// DisplayModule DM-OLED13-637 datasheet, pages 7 and 8.
oled_pcb_w = 35.4;
oled_pcb_h = 33.5;
oled_pcb_t = 1.3;      // module 2.7 total minus the glass
oled_hole_dx = 30.4;   // hole centres
oled_hole_dy = 28.5;
oled_hole_d = 2.5;     // not in the datasheet: measure in H1 (generic modules: 2.5 to 3)
oled_glass_w = 34.5;
oled_glass_h = 23.0;
oled_glass_t = 1.4;
oled_glass_dy = 0;     // glass offset from the PCB centre: measure in H1
oled_view_w = 29.42;   // active area
oled_view_h = 14.70;
oled_view_dy = 0;      // active area offset from the PCB centre: measure in H1
oled_pin_edge = 2.5;   // pin row distance from the PCB's top edge
oled_pin_span = 11.0;  // four pins at 2.54 mm, plus solder
oled_pin_room = 2.6;   // behind the PCB: soldered wire ends, no header fitted

// ---------------------------------------------------------------- push button (Omron B3F, 6 × 6 mm)
btn_body = 6.2;        // 6 ± 0.2
btn_body_h = 3.5;      // body 3.4
btn_total_h = 5.2;     // 5 ± 0.2 above the PCB (B3F-1020 height option)
btn_act_d = 3.5;
btn_leg_span = 6.5;    // pins 6.5 × 4.5

// ---------------------------------------------------------------- wires
wire_d = 1.0;        // 28 AWG hook-up wire with insulation
wire_bundle = 4;     // most wires side by side: the OLED's four

// ---------------------------------------------------------------- 4×4 membrane keypad (Bla T9)
// Parallax 27899 datasheet: 69 × 76 mm, ribbon 20 × 88 mm, 8 pins.
kp_w = 69.0;
kp_h = 76.0;
kp_t = 1.0;            // not in the datasheet: measure in H1
kp_tail_w = 20.0;
kp_conn_w = 20.6;      // 8 × 2.54 mm female connector (pitch: measure in H1)
kp_conn_room = [22, 12, 6]; // the connector, a male header in it, and the bent wires

// ---------------------------------------------------------------- M5Stack CardKB v1.1 (Bla CardKB)
// docs.m5stack.com/en/unit/cardkb_1.1 and its drawing: 84 × 54 × 6.3, R5 corners, no holes.
ckb_w = 84.0;
ckb_h = 54.0;
ckb_t = 6.3;           // set by the side-entry Grove socket
ckb_r = 5.0;
ckb_pcb_t = 1.0;
ckb_key_h = 2.75;      // key tops above the PCB
ckb_grove_y = [11, 19];// Grove socket on the left short edge, from the top edge
ckb_grove_room = 12;   // the plug and the cable's bend beside that edge
mosfet_room = [14, 7, 4]; // SOT-23 MOSFET and 100 kΩ resistor on wires, in heat-shrink

// ---------------------------------------------------------------- fasteners
m2_pilot = 1.7;      // M2 self-tapping screw into a printed boss
m2_clear = 2.4;
m2_head_d = 4.2;
m2_head_h = 1.6;
m2_nut_af = 4.3;     // M2 nut across flats plus clearance
m2_nut_h = 1.8;

// ---------------------------------------------------------------- neck band
// Neck circumference at the base, ANSUR II (2012) public data: women mean 371, men mean 435,
// men 95th percentile 479 mm. The band is an open C that rests on the base of the neck; its
// inner line clears a circle of this circumference by band_clear.
neck_base_circ = 435;
band_clear = 10;
band_h = 11;         // band height at the back
band_back_w = 8.0;   // band thickness (radial) at the back
band_front_w = 6.5;  // next to the end blocks
// The arms end at these angles from the side (0 = straight out to the side, 90 = front). The user's
// drawing (2026-12-08): a short right arm, and a long left arm that ends in an elbow pivot.
arm_short_t = 40;
arm_long_t = 80;
// The band folds like glasses (user, 2026-12-08, after the OUVER SMART "BEND" model): a rear arc
// and two side arms on vertical M2 pivots at the sides. Each pivot is a lap joint: the arc holds
// the upper half of a round disc, the arm the lower half; the screw's tension gives the friction.
band_hinge_t = 0;    // pivot angle (0 = straight out to the side)
hinge_d = 12;        // pivot disc
hinge_gap = 0.2;     // between the two halves; the screw closes it
band_c = 2.0;        // edge chamfer of the band's section (rounder look)
// All electronics sit in the display head (user, 2026-12-08: one body, no wires along the band).

// ---------------------------------------------------------------- boom (the display arm)
// A flat arm under the left arm's end, on a vertical M2 pivot (the elbow). Worn, it swings in to
// the body's middle line and carries the head; closed, it folds back under the left arm.
boom_t = 7;          // vertical thickness (the head's knuckle diameter)
boom_w0 = 10;        // width at the elbow
boom_w = 8;          // width at the head's hinge (between the head's knuckles)
boom_l1 = 15;        // curve handle leaving the elbow, along the arm's direction
boom_l2 = 20;        // straight run into the head's hinge, along +y
head_fwd = 140;      // the head's hinge axis, forward of the neck's centre; short enough that the closed head sits inside the ring (user, 2026-12-08)
elbow_screw_l = 16;  // M2 countersunk through the arm's disc into a nut in the boom's disc

// ---------------------------------------------------------------- display head
head_r = 8;          // corner radius seen from the face
head_cf = 2.5;       // front edge round
head_cb = 2.5;       // back edge round
knuckle_d = 7;
knuckle_w = 5;
head_standoff_d = 4.0;
head_tilt = 65;      // display face elevation above horizontal, set by the friction hinge (0..90)
