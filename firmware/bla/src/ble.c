/*
 * Bluetooth side of a Bla keyboard (docs/protocol.md sections 1 to 3 and 8): the Ouver and Battery
 * services, pairing with LE Secure Connections where the user types Android's passkey on the
 * keyboard (IO capability KeyboardOnly), one bond, and the connection interval. The bonding rules
 * are the display's (firmware/display/src/ble.c); only the passkey direction and the absence of a
 * display and an Audio characteristic differ. Key handling is in controller.c.
 */
#include <zephyr/bluetooth/bluetooth.h>
#include <zephyr/bluetooth/conn.h>
#include <zephyr/bluetooth/gatt.h>
#include <zephyr/bluetooth/uuid.h>
#include <zephyr/kernel.h>
#include <zephyr/settings/settings.h>

#include "hw.h"

#define OUVER_UUID(n) BT_UUID_128_ENCODE(0x4f550100 + (n), 0x8e4a, 0x4c6e, 0x9b5a, 0x0d0a4f757665)

static const struct bt_uuid_128 svc_uuid = BT_UUID_INIT_128(OUVER_UUID(0));
static const struct bt_uuid_128 info_uuid = BT_UUID_INIT_128(OUVER_UUID(1));
static const struct bt_uuid_128 control_uuid = BT_UUID_INIT_128(OUVER_UUID(2));
static const struct bt_uuid_128 events_uuid = BT_UUID_INIT_128(OUVER_UUID(3));

/* Pairing is open for this long after start or after the bond is deleted. */
#define PAIRING_WINDOW K_SECONDS(120)

/*
 * Keyboard link: a 15 to 30 ms interval keeps a key's delay short, and a peripheral latency of 30
 * lets the radio skip up to 30 idle events (about 0.5 to 0.9 s asleep). A key is sent at the next
 * event. Supervision timeout 4 s, above the 2 x (1 + 30) x 30 ms that latency needs.
 */
#define KEYBOARD_PARAM BT_LE_CONN_PARAM(12, 24, 30, 400)
#define FAST_ADV_TIME K_SECONDS(30)

static struct bt_conn *current;
static struct bt_conn *pairing; /* the link that asked for a passkey */
static bool window_open;
static bool events_on;
static bool battery_on;
static uint8_t battery_value;

static void start_advertising(bool fast);

/* ---- Who may write --------------------------------------------------------------------- */

static void count_bond(const struct bt_bond_info *info, void *data)
{
	ARG_UNUSED(info);
	(*(int *)data)++;
}

static int bond_count(void)
{
	int n = 0;

	bt_foreach_bond(BT_ID_DEFAULT, count_bond, &n);
	return n;
}

static bool is_bonded_peer(struct bt_conn *conn)
{
	struct bt_conn_info info;

	return bt_conn_get_info(conn, &info) == 0 && bt_le_bond_exists(BT_ID_DEFAULT, info.le.dst);
}

/* ---- GATT ---------------------------------------------------------------------------- */

static ssize_t read_info(struct bt_conn *conn, const struct bt_gatt_attr *attr, void *buf,
			 uint16_t len, uint16_t offset)
{
	uint8_t packet[32];
	size_t n = bla_info_packet(packet, sizeof(packet));

	return bt_gatt_attr_read(conn, attr, buf, len, offset, packet, n);
}

static ssize_t write_control(struct bt_conn *conn, const struct bt_gatt_attr *attr, const void *buf,
			     uint16_t len, uint16_t offset, uint8_t flags)
{
	ARG_UNUSED(attr);
	ARG_UNUSED(flags);
	/* The permission already needs an authenticated link; this also needs LESC and the bond. */
	if (!bla_write_allowed(bt_conn_get_security(conn), is_bonded_peer(conn))) {
		return BT_GATT_ERR(BT_ATT_ERR_AUTHENTICATION);
	}
	if (offset != 0) {
		return BT_GATT_ERR(BT_ATT_ERR_INVALID_OFFSET);
	}
	bla_control_write(buf, len);
	return len;
}

static void events_ccc(const struct bt_gatt_attr *attr, uint16_t value)
{
	ARG_UNUSED(attr);
	events_on = value == BT_GATT_CCC_NOTIFY;
}

#define AUTH_RW (BT_GATT_PERM_READ_AUTHEN | BT_GATT_PERM_WRITE_AUTHEN)

/* No Audio characteristic: a keyboard has no microphone (protocol section 2). */
BT_GATT_SERVICE_DEFINE(ouver_svc,
	BT_GATT_PRIMARY_SERVICE(&svc_uuid),
	BT_GATT_CHARACTERISTIC(&info_uuid.uuid, BT_GATT_CHRC_READ, BT_GATT_PERM_READ_AUTHEN,
			       read_info, NULL, NULL),
	BT_GATT_CHARACTERISTIC(&control_uuid.uuid, BT_GATT_CHRC_WRITE, BT_GATT_PERM_WRITE_AUTHEN,
			       NULL, write_control, NULL),
	BT_GATT_CHARACTERISTIC(&events_uuid.uuid, BT_GATT_CHRC_NOTIFY, BT_GATT_PERM_NONE,
			       NULL, NULL, NULL),
	BT_GATT_CCC(events_ccc, AUTH_RW),
);

/* Zephyr's BAS service has fixed open permissions; the protocol needs authenticated ones. */
static ssize_t read_battery(struct bt_conn *conn, const struct bt_gatt_attr *attr, void *buf,
			    uint16_t len, uint16_t offset)
{
	return bt_gatt_attr_read(conn, attr, buf, len, offset, &battery_value, 1);
}

static void battery_ccc(const struct bt_gatt_attr *attr, uint16_t value)
{
	ARG_UNUSED(attr);
	battery_on = value == BT_GATT_CCC_NOTIFY;
}

BT_GATT_SERVICE_DEFINE(battery_svc,
	BT_GATT_PRIMARY_SERVICE(BT_UUID_BAS),
	BT_GATT_CHARACTERISTIC(BT_UUID_BAS_BATTERY_LEVEL, BT_GATT_CHRC_READ | BT_GATT_CHRC_NOTIFY,
			       BT_GATT_PERM_READ_AUTHEN, read_battery, NULL, NULL),
	BT_GATT_CCC(battery_ccc, AUTH_RW),
);

/* Attribute indexes of the notified values (service declaration is index 0). */
#define EVENTS_VALUE (&ouver_svc.attrs[6])
#define BATTERY_VALUE (&battery_svc.attrs[2])

int ble_notify_event(const uint8_t *packet, size_t len)
{
	struct bt_conn *conn = current;

	if (!conn || !events_on) {
		return -ENOTCONN;
	}
	/* Called on bla_key_q, so it may wait for a free buffer instead of losing a key. */
	return bt_gatt_notify(conn, EVENTS_VALUE, packet, len);
}

void ble_notify_battery(uint8_t percent)
{
	battery_value = percent;
	if (current && battery_on) {
		bt_gatt_notify(current, BATTERY_VALUE, &battery_value, 1);
	}
}

/* ---- Pairing window ----------------------------------------------------------------------- */

static void window_close(struct k_work *work)
{
	ARG_UNUSED(work);
	window_open = false;
	led_pairing_blink(false);
}

static K_WORK_DELAYABLE_DEFINE(window_work, window_close);

static void open_window(void)
{
	window_open = true;
	k_work_reschedule(&window_work, PAIRING_WINDOW);
	led_pairing_blink(true);
}

/* ---- Pairing ----------------------------------------------------------------------------- */

/* [pairing] is set on the Bluetooth thread and used on bla_key_q, where the passkey is typed. */
static K_MUTEX_DEFINE(pair_lock);

static void end_pairing(void)
{
	k_mutex_lock(&pair_lock, K_FOREVER);
	if (pairing) {
		bt_conn_unref(pairing);
		pairing = NULL;
	}
	k_mutex_unlock(&pair_lock);
	bla_pairing_ended();
}

static void auth_passkey_entry(struct bt_conn *conn)
{
	k_mutex_lock(&pair_lock, K_FOREVER);
	if (pairing) {
		bt_conn_unref(pairing);
	}
	pairing = bt_conn_ref(conn);
	k_mutex_unlock(&pair_lock);
	bla_passkey_requested();
}

void ble_passkey_entry(unsigned int passkey)
{
	k_mutex_lock(&pair_lock, K_FOREVER);
	if (pairing) {
		bt_conn_auth_passkey_entry(pairing, passkey);
	}
	k_mutex_unlock(&pair_lock);
}

void ble_passkey_cancel(void)
{
	k_mutex_lock(&pair_lock, K_FOREVER);
	if (pairing) {
		bt_conn_auth_cancel(pairing);
	}
	k_mutex_unlock(&pair_lock);
}

static void auth_cancel(struct bt_conn *conn)
{
	ARG_UNUSED(conn);
	end_pairing();
	led_flash(LED_RED, 1000);
}

static enum bt_security_err auth_pairing_accept(struct bt_conn *conn,
						const struct bt_conn_pairing_feat *const feat)
{
	ARG_UNUSED(conn);
	ARG_UNUSED(feat);
	/* One bond per device: a second phone is refused, and so is any phone after the window. */
	if (!window_open || bond_count() > 0) {
		return BT_SECURITY_ERR_PAIR_NOT_ALLOWED;
	}
	return BT_SECURITY_ERR_SUCCESS;
}

/* Only passkey_entry: Zephyr then pairs as KeyboardOnly. */
static struct bt_conn_auth_cb auth_cb = {
	.passkey_entry = auth_passkey_entry,
	.cancel = auth_cancel,
	.pairing_accept = auth_pairing_accept,
};

static void pairing_complete(struct bt_conn *conn, bool bonded)
{
	struct bt_conn_info info;

	end_pairing();
	if (bonded && bt_conn_get_info(conn, &info) == 0) {
		bt_le_filter_accept_list_add(info.le.dst);
		window_open = false;
		k_work_cancel_delayable(&window_work);
		led_pairing_blink(false);
		led_flash(LED_GREEN, 1000);
	}
}

static void pairing_failed(struct bt_conn *conn, enum bt_security_err reason)
{
	ARG_UNUSED(conn);
	ARG_UNUSED(reason);
	end_pairing();
	led_flash(LED_RED, 1000);
}

static struct bt_conn_auth_info_cb auth_info_cb = {
	.pairing_complete = pairing_complete,
	.pairing_failed = pairing_failed,
};

/* ---- Connection ------------------------------------------------------------------------- */

static void connected(struct bt_conn *conn, uint8_t err)
{
	if (err) {
		return;
	}
	current = bt_conn_ref(conn);
	bla_connected(bt_gatt_get_mtu(conn) - 3);
	bt_conn_le_param_update(conn, KEYBOARD_PARAM);
}

static void disconnected(struct bt_conn *conn, uint8_t reason)
{
	ARG_UNUSED(reason);
	if (conn == current) {
		bt_conn_unref(current);
		current = NULL;
		events_on = false;
		battery_on = false;
		end_pairing();
		bla_disconnected();
	}
}

static void recycled(void)
{
	/* Connectable advertising does not restart by itself after a connection ends. */
	start_advertising(true);
}

BT_CONN_CB_DEFINE(conn_callbacks) = {
	.connected = connected,
	.disconnected = disconnected,
	.recycled = recycled,
};

static void mtu_updated(struct bt_conn *conn, uint16_t tx, uint16_t rx)
{
	ARG_UNUSED(rx);
	if (conn == current) {
		bla_set_packet_size(tx - 3);
	}
}

static struct bt_gatt_cb gatt_callbacks = {
	.att_mtu_updated = mtu_updated,
};

/* ---- Advertising -------------------------------------------------------------------------- */

static const struct bt_data ad[] = {
	BT_DATA_BYTES(BT_DATA_FLAGS, BT_LE_AD_GENERAL | BT_LE_AD_NO_BREDR),
	BT_DATA_BYTES(BT_DATA_UUID128_ALL, OUVER_UUID(0)),
};

static const struct bt_data sd[] = {
	BT_DATA(BT_DATA_NAME_COMPLETE, CONFIG_BT_DEVICE_NAME, sizeof(CONFIG_BT_DEVICE_NAME) - 1),
};

static void slow_down(struct k_work *work)
{
	ARG_UNUSED(work);
	if (!current) {
		start_advertising(false);
	}
}

static K_WORK_DELAYABLE_DEFINE(slow_work, slow_down);

/*
 * Fast advertising (100 ms) for 30 s after start, a lost link or a key press, so the phone
 * reconnects quickly, then slow (1 s) to save power. With a bond only the bonded phone may connect.
 */
static void start_advertising(bool fast)
{
	uint32_t options = BT_LE_ADV_OPT_CONN;
	struct bt_le_adv_param param;

	if (bond_count() > 0) {
		options |= BT_LE_ADV_OPT_FILTER_CONN;
	}
	param = (struct bt_le_adv_param)BT_LE_ADV_PARAM_INIT(
		options, fast ? BT_GAP_ADV_FAST_INT_MIN_2 : BT_GAP_ADV_SLOW_INT_MIN,
		fast ? BT_GAP_ADV_FAST_INT_MAX_2 : BT_GAP_ADV_SLOW_INT_MAX, NULL);

	bt_le_adv_stop();
	if (bt_le_adv_start(&param, ad, ARRAY_SIZE(ad), sd, ARRAY_SIZE(sd)) == 0 && fast) {
		k_work_reschedule(&slow_work, FAST_ADV_TIME);
	}
}

static void wake_work_fn(struct k_work *work)
{
	ARG_UNUSED(work);
	if (!current) {
		start_advertising(true);
	}
}

static K_WORK_DEFINE(wake_work, wake_work_fn);

void ble_wake(void)
{
	/* Already fast: nothing to do. Otherwise restart on the system work queue, like the timers. */
	if (!current && !k_work_delayable_is_pending(&slow_work)) {
		k_work_submit(&wake_work);
	}
}

static void add_to_accept_list(const struct bt_bond_info *info, void *data)
{
	ARG_UNUSED(data);
	bt_le_filter_accept_list_add(&info->addr);
}

void ble_forget_bond(void)
{
	if (current) {
		bt_conn_disconnect(current, BT_HCI_ERR_REMOTE_USER_TERM_CONN);
	}
	bt_le_adv_stop();
	bt_unpair(BT_ID_DEFAULT, BT_ADDR_LE_ANY);
	bt_le_filter_accept_list_clear();
	led_flash(LED_RED, 300);
	open_window();
	/* With a link up, advertising restarts when it is recycled. */
	if (!current) {
		start_advertising(true);
	}
}

int ble_init(void)
{
	int err = bt_enable(NULL);

	if (!err) {
		err = settings_load();
	}
	if (!err) {
		err = bt_conn_auth_cb_register(&auth_cb);
	}
	if (!err) {
		err = bt_conn_auth_info_cb_register(&auth_info_cb);
	}
	if (err) {
		return err;
	}
	bt_gatt_cb_register(&gatt_callbacks);
	bt_le_filter_accept_list_clear();
	bt_foreach_bond(BT_ID_DEFAULT, add_to_accept_list, NULL);
	if (bond_count() == 0) {
		open_window();
	}
	start_advertising(true);
	return 0;
}
