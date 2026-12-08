/*
 * Bond-reset button shared by every Ouver board: the board overlay gives `zephyr,user` the
 * bond-button-gpios property (D1 / P0.03 to GND with the internal pull-up).
 */
#ifndef OUVER_BUTTON_H_
#define OUVER_BUTTON_H_

/* Bond-reset button: [held] runs on the system work queue after a 3 s hold. */
int button_init(void (*held)(void));

#endif /* OUVER_BUTTON_H_ */
