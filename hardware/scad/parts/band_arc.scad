// Printable part: the neck band's rear arc, printed upside down (top face on the bed), so the
// upper halves of the pivot discs lie on the bed.
include <../neck_band.scad>
translate([0, 0, band_h]) rotate([180, 0, 0]) band_arc();
