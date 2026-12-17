package com.derbal.magicremote.hid

/**
 * Composite HID report descriptor. The phone registers ONE Bluetooth HID device that
 * exposes four logically separate functions, each with its own Report ID:
 *
 *  - ID 1  Mouse     : 3 buttons + relative X/Y + wheel  → real pointer on Android TV
 *  - ID 2  Keyboard  : arrows / Enter                     → D-pad navigation
 *  - ID 3  Consumer  : volume, mute, Home, Back, voice    → TV system keys
 *  - ID 4  Gamepad   : 16 buttons, left stick X/Y, right stick Z/Rz, brake/gas
 *
 * IMPORTANT: the gamepad collection is included from phase 1 on purpose. Android TV
 * caches the descriptor at pairing time; changing it later would force the user to
 * unpair/re-pair. Mouse and gamepad stay independent: the gamepad never sends pointer
 * motion and the mouse never sends joystick axes.
 */
object HidDescriptor {
    const val ID_MOUSE: Int = 1
    const val ID_KEYBOARD: Int = 2
    const val ID_CONSUMER: Int = 3
    const val ID_GAMEPAD: Int = 4

    val DESCRIPTOR: ByteArray = bytes(
        // ---------------- Mouse (Report ID 1) ----------------
        0x05, 0x01,        // Usage Page (Generic Desktop)
        0x09, 0x02,        // Usage (Mouse)
        0xA1, 0x01,        // Collection (Application)
        0x85, ID_MOUSE,    //   Report ID (1)
        0x09, 0x01,        //   Usage (Pointer)
        0xA1, 0x00,        //   Collection (Physical)
        0x05, 0x09,        //     Usage Page (Button)
        0x19, 0x01,        //     Usage Minimum (1)
        0x29, 0x03,        //     Usage Maximum (3)
        0x15, 0x00,        //     Logical Minimum (0)
        0x25, 0x01,        //     Logical Maximum (1)
        0x95, 0x03,        //     Report Count (3)
        0x75, 0x01,        //     Report Size (1)
        0x81, 0x02,        //     Input (Data,Var,Abs)
        0x95, 0x01,        //     Report Count (1)
        0x75, 0x05,        //     Report Size (5)
        0x81, 0x03,        //     Input (Const) padding
        0x05, 0x01,        //     Usage Page (Generic Desktop)
        0x09, 0x30,        //     Usage (X)
        0x09, 0x31,        //     Usage (Y)
        0x09, 0x38,        //     Usage (Wheel)
        0x15, 0x81,        //     Logical Minimum (-127)
        0x25, 0x7F,        //     Logical Maximum (127)
        0x75, 0x08,        //     Report Size (8)
        0x95, 0x03,        //     Report Count (3)
        0x81, 0x06,        //     Input (Data,Var,Rel)
        0xC0,              //   End Collection
        0xC0,              // End Collection

        // ---------------- Keyboard (Report ID 2) ----------------
        0x05, 0x01,        // Usage Page (Generic Desktop)
        0x09, 0x06,        // Usage (Keyboard)
        0xA1, 0x01,        // Collection (Application)
        0x85, ID_KEYBOARD, //   Report ID (2)
        0x05, 0x07,        //   Usage Page (Keyboard/Keypad)
        0x19, 0xE0,        //   Usage Minimum (Left Control)
        0x29, 0xE7,        //   Usage Maximum (Right GUI)
        0x15, 0x00,        //   Logical Minimum (0)
        0x25, 0x01,        //   Logical Maximum (1)
        0x75, 0x01,        //   Report Size (1)
        0x95, 0x08,        //   Report Count (8)
        0x81, 0x02,        //   Input (Data,Var,Abs) modifiers
        0x95, 0x01,        //   Report Count (1)
        0x75, 0x08,        //   Report Size (8)
        0x81, 0x01,        //   Input (Const) reserved
        0x95, 0x06,        //   Report Count (6)
        0x75, 0x08,        //   Report Size (8)
        0x15, 0x00,        //   Logical Minimum (0)
        0x25, 0x65,        //   Logical Maximum (101)
        0x05, 0x07,        //   Usage Page (Keyboard/Keypad)
        0x19, 0x00,        //   Usage Minimum (0)
        0x29, 0x65,        //   Usage Maximum (101)
        0x81, 0x00,        //   Input (Data,Array)
        0xC0,              // End Collection

        // ---------------- Consumer control (Report ID 3) ----------------
        0x05, 0x0C,        // Usage Page (Consumer)
        0x09, 0x01,        // Usage (Consumer Control)
        0xA1, 0x01,        // Collection (Application)
        0x85, ID_CONSUMER, //   Report ID (3)
        0x15, 0x00,        //   Logical Minimum (0)
        0x26, 0xFF, 0x03,  //   Logical Maximum (1023)
        0x19, 0x00,        //   Usage Minimum (0)
        0x2A, 0xFF, 0x03,  //   Usage Maximum (1023)
        0x75, 0x10,        //   Report Size (16)
        0x95, 0x01,        //   Report Count (1)
        0x81, 0x00,        //   Input (Data,Array)
        0xC0,              // End Collection

        // ---------------- Gamepad (Report ID 4) ----------------
        0x05, 0x01,        // Usage Page (Generic Desktop)
        0x09, 0x05,        // Usage (Game Pad)
        0xA1, 0x01,        // Collection (Application)
        0x85, ID_GAMEPAD,  //   Report ID (4)
        0x05, 0x09,        //   Usage Page (Button)
        0x19, 0x01,        //   Usage Minimum (1)
        0x29, 0x10,        //   Usage Maximum (16)
        0x15, 0x00,        //   Logical Minimum (0)
        0x25, 0x01,        //   Logical Maximum (1)
        0x75, 0x01,        //   Report Size (1)
        0x95, 0x10,        //   Report Count (16)
        0x81, 0x02,        //   Input (Data,Var,Abs)
        0x05, 0x01,        //   Usage Page (Generic Desktop)
        0x09, 0x30,        //   Usage (X)   left stick  → steering
        0x09, 0x31,        //   Usage (Y)   left stick
        0x09, 0x32,        //   Usage (Z)   right stick X (camera — kept at 0)
        0x09, 0x35,        //   Usage (Rz)  right stick Y (camera — kept at 0)
        0x15, 0x81,        //   Logical Minimum (-127)
        0x25, 0x7F,        //   Logical Maximum (127)
        0x75, 0x08,        //   Report Size (8)
        0x95, 0x04,        //   Report Count (4)
        0x81, 0x02,        //   Input (Data,Var,Abs)
        0x05, 0x02,        //   Usage Page (Simulation Controls)
        0x09, 0xC5,        //   Usage (Brake)        → AXIS_BRAKE
        0x09, 0xC4,        //   Usage (Accelerator)  → AXIS_GAS
        0x15, 0x00,        //   Logical Minimum (0)
        0x26, 0xFF, 0x00,  //   Logical Maximum (255)
        0x75, 0x08,        //   Report Size (8)
        0x95, 0x02,        //   Report Count (2)
        0x81, 0x02,        //   Input (Data,Var,Abs)
        0xC0               // End Collection
    )

    private fun bytes(vararg v: Int): ByteArray = ByteArray(v.size) { v[it].toByte() }
}

/** HID keyboard usages (page 0x07) used for TV navigation. */
enum class KeyboardKey(val usage: Int) {
    ENTER(0x28), ESCAPE(0x29),
    RIGHT(0x4F), LEFT(0x50), DOWN(0x51), UP(0x52)
}

/** HID consumer usages (page 0x0C). Android maps these via Generic.kl. */
enum class ConsumerKey(val usage: Int) {
    VOLUME_UP(0x00E9),
    VOLUME_DOWN(0x00EA),
    MUTE(0x00E2),
    PLAY_PAUSE(0x00CD),
    VOICE_COMMAND(0x00CF), // → KEYCODE_VOICE_ASSIST on recent Android (to be verified on R4G)
    AC_SEARCH(0x0221),     // → KEYCODE_SEARCH (fallback for the voice button)
    AC_HOME(0x0223),       // → KEYCODE_HOME
    AC_BACK(0x0224)        // → KEYCODE_BACK
}

object MouseButton {
    const val LEFT = 0x01
    const val RIGHT = 0x02
    const val MIDDLE = 0x04
}
