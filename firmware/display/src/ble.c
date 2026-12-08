/*
 * Bluetooth side of docs/protocol.md sections 1 to 3 and 8: the Ouver and Battery services, pairing
 * with a passkey on the display, one bond, and the connection interval. Message handling is in
 * controller.c; this file only checks who may write and moves packets in and out.
 */
#include <zephyr/bluetooth/bluetooth.h>
#include <zephyr/bluetooth/conn.h>
#include <zephyr/bluetooth/gatt.h>
#include <zephyr/bluetooth/uuid.h>
#include <zephyr/kernel.h>
#include <zephyr/settings/settings.h>

#include "controller.h"
#include "hw.h"
#include "ui_text.h"

#define OUVER_UUID(n) BT_UUID_128_ENCODE(0x4f550100 + (n), 0x8e4a, 0x4c6e, 0x9b5a, 0x0d0a4f757665)

static const struct bt_uuid_128 svc_uuid = BT_UUID_INIT_128(OUVER_UUID(0));
static const struct bt_uuid_128 info_uuid = BT_UUID_INIT_128(OUVER_UUID(1));
static const struct bt_uuid_128 control_uuid = BT_UUID_INIT_128(OUVER_UUID(2));
static const struct bt_uuid_128 events_uuid = BT_UUID_INIT_128(OUVER_UUID(3));
static const struct bt_uuid_128 audio_uuid = BT_UUID_INIT_128(OUVER_UUID(4));

/* Pairing is open for this long after start or after the bond is deleted. */
#define PAIRING_WINDOW K_SECONDS(120)
/* The passkey stays up until pairing ends; Android's dialog gives the user 30 s. */
#define PASSKEY_REFRESH K_SECONDS(10)
#define PASSKEY_REFRESHES 3

/* Intervals in 1.25 ms units, supervision timeout in 10 ms units. */
#define ACTIVE_PARAM BT_LE_CONN_PARAM(24, 40, 0, 400)  /* 30 to 50 ms, while pages flow */
#define IDLE_PARAM BT_LE_CONN_PARAM(800, 800, 0, 600)  /* 1 s, idle */
#define FAST_ADV_TIME K_SECONDS(30)

static struct bt_conn *current;
static bool window_open;
static bool events_on;
static bool battery_on;
static bool audio_on;
static uint8_t battery_value;

/*
 * Audio notifications in flight. bt_gatt_notify() waits for an ATT buffer when called from the
 * microphone thread, which would stall the microphone on a slow link; past this many unsent blocks
 * a new one is dropped instead (the phone sees the sequence gap). Kept below CONFIG_BT_ATT_TX_COUNT,
 * so events and battery notifications still find a buffer.
 */
#define AUDIO_IN_FLIGHT 6
static K_SEM_DEFINE(audio_slots, AUDIO_IN_FLIGHT, AUDIO_IN_FLIGHT);
static struct screen own;
static uint32_t shown_passkey;
static int passkey_left;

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
	size_t n = ctrl_info_packet(packet, sizeof(packet));

	return bt_gatt_attr_read(conn, attr, buf, len, offset, packet, n);
}

static ssize_t write_control(struct bt_conn *conn, const struct bt_gatt_attr *attr, const void *buf,
			     uint16_t len, uint16_t offset, uint8_t flags)
{
	ARG_UNUSED(attr);
	ARG_UNUSED(flags);
	/* The permission already needs an authenticated link; this also needs LESC and the bond. */
	if (!ctrl_write_allowed(bt_conn_get_security(conn), is_bonded_peer(conn))) {
		return BT_GATT_ERR(BT_ATT_ERR_AUTHENTICATION);
	}
	if (offset != 0) {
		return BT_GATT_ERR(BT_ATT_ERR_INVALID_OFFSET);
	}
	ctrl_control_write(buf, len);
	return len;
}

static void events_ccc(const struct bt_gatt_attr *attr, uint16_t value)
{
	ARG_UNUSED(attr);
	events_on = value == BT_GATT_CCC_NOTIFY;
}

static void audio_ccc(const struct bt_gatt_attr *attr, uint16_t value)
{
	ARG_UNUSED(attr);
	audio_on = value == BT_GATT_CCC_NOTIFY;
}

#define AUTH_RW (BT_GATT_PERM_READ_AUTHEN | BT_GATT_PERM_WRITE_AUTHEN)

BT_GATT_SERVICE_DEFINE(ouver_svc,
	BT_GATT_PRIMARY_SERVICE(&svc_uuid),
	BT_GATT_CHARACTERISTIC(&info_uuid.uuid, BT_GATT_CHRC_READ, BT_GATT_PERM_READ_AUTHEN,
			       read_info, NULL, NULL),
	BT_GATT_CHARACTERISTIC(&control_uuid.uuid, BT_GATT_CHRC_WRITE, BT_GATT_PERM_WRITE_AUTHEN,
			       NULL, write_control, NULL),
	BT_GATT_CHARACTERISTIC(&events_uuid.uuid, BT_GATT_CHRC_NOTIFY, BT_GATT_PERM_NONE,
			       NULL, NULL, NULL),
	BT_GATT_CCC(events_ccc, AUTH_RW),
	BT_GATT_CHARACTERISTIC(&audio_uuid.uuid, BT_GATT_CHRC_NOTIFY, BT_GATT_PERM_NONE,
			       NULL, NULL, NULL),
	BT_GATT_CCC(audio_ccc, AUTH_RW),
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
#define AUDIO_VALUE (&ouver_svc.attrs[9])
#define BATTERY_VALUE (&battery_svc.attrs[2])

static void audio_sent(struct bt_conn *conn, void *user_data)
{
	ARG_UNUSED(conn);
	ARG_UNUSED(user_data);
	k_sem_give(&audio_slots);
}

int ble_notify_audio(const uint8_t *packet, size_t len)
{
	if (!current || !audio_on) {
		return -ENOTCONN;
	}
	if (k_sem_take(&audio_slots, K_NO_WAIT) != 0) {
		return -ENOBUFS;
	}
	struct bt_gatt_notify_params params = {
		.attr = AUDIO_VALUE,
		.data = packet,
		.len = len,
		.func = audio_sent,
	};
	int err = bt_gatt_notify_cb(current, &params);

	if (err) {
		k_sem_give(&audio_slots);
	}
	return err;
}

int ble_notify_event(const uint8_t *packet, size_t len)
{
	if (!current || !events_on) {
		return -ENOTCONN;
	}
	return bt_gatt_notify(current, EVENTS_VALUE, packet, len);
}

void ble_notify_battery(uint8_t percent)
{
	battery_value = percent;
	if (current && battery_on) {
		bt_gatt_notify(current, BATTERY_VALUE, &battery_value, 1);
	}
}

void ble_link_active(bool active)
{
	if (current) {
		bt_conn_le_param_update(current, active ? ACTIVE_PARAM : IDLE_PARAM);
	}
}

/* ---- Own screens ------------------------------------------------------------------------ */

static void show_message(const char *title, const char *line)
{
	const char *const lines[] = {line};

	screen_message(&own, title, lines, line ? 1 : 0);
	ctrl_show_own(&own);
}

static void passkey_refresh(struct k_work *work)
{
	if (passkey_left-- > 0) {
		screen_passkey(&own, shown_passkey);
		ctrl_show_own(&own);
		k_work_schedule(k_work_delayable_from_work(work), PASSKEY_REFRESH);
	}
}

static K_WORK_DELAYABLE_DEFINE(passkey_work, passkey_refresh);

static void window_close(struct k_work *work)
{
	ARG_UNUSED(work);
	window_open = false;
}

static K_WORK_DELAYABLE_DEFINE(window_work, window_close);

static void open_window(void)
{
	window_open = true;
	k_work_reschedule(&window_work, PAIRING_WINDOW);
	show_message(STR_READY_PAIR, STR_READY_PAIR_HINT);
}

/* ---- Pairing ----------------------------------------------------------------------------- */

static void auth_passkey_display(struct bt_conn *conn, unsigned int passkey)
{
	ARG_UNUSED(conn);
	shown_passkey = passkey;
	passkey_left = PASSKEY_REFRESHES;
	k_work_reschedule(&passkey_work, K_NO_WAIT);
}

static void auth_cancel(struct bt_conn *conn)
{
	ARG_UNUSED(conn);
	passkey_left = 0;
	show_message(STR_PAIR_FAILED, NULL);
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

static struct bt_conn_auth_cb auth_cb = {
	.passkey_display = auth_passkey_display,
	.cancel = auth_cancel,
	.pairing_accept = auth_pairing_accept,
};

static void pairing_complete(struct bt_conn *conn, bool bonded)
{
	struct bt_conn_info info;

	passkey_left = 0;
	if (bonded && bt_conn_get_info(conn, &info) == 0) {
		bt_le_filter_accept_list_add(info.le.dst);
		window_open = false;
		k_work_cancel_delayable(&window_work);
		show_message(STR_PAIRED, NULL);
	}
}

static void pairing_failed(struct bt_conn *conn, enum bt_security_err reason)
{
	ARG_UNUSED(conn);
	ARG_UNUSED(reason);
	passkey_left = 0;
	show_message(STR_PAIR_FAILED, NULL);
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
	ctrl_connected(bt_gatt_get_mtu(conn) - 3);
	/* Ask for the long interval at once; the first page asks for the short one. */
	bt_conn_le_param_update(conn, IDLE_PARAM);
}

static void disconnected(struct bt_conn *conn, uint8_t reason)
{
	ARG_UNUSED(reason);
	if (conn == current) {
		bt_conn_unref(current);
		current = NULL;
		events_on = false;
		battery_on = false;
		audio_on = false;
		/* Blocks still queued on the lost link may never report back: free their slots (the count is capped). */
		for (int i = 0; i < AUDIO_IN_FLIGHT; i++) {
			k_sem_give(&audio_slots);
		}
		ctrl_disconnected();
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
		ctrl_set_packet_size(tx - 3);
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
	BT_DATA(BT_DATA_NAME_COMPLETE, STR_DEVICE_NAME, sizeof(STR_DEVICE_NAME) - 1),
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
 * Fast advertising (100 ms) for 30 s after start or a lost link, so the phone reconnects quickly,
 * then slow (1 s) to save power. With a bond only the bonded phone may connect.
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
	show_message(STR_BOND_CLEARED, NULL);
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
	} else {
		show_message(STR_READY_TITLE, STR_WAITING);
	}
	start_advertising(true);
	return 0;
}
