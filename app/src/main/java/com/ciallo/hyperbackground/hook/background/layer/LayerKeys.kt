package com.ciallo.hyperbackground.hook.background.layer

import com.ciallo.hyperbackground.BuildConfig

// Namespace Xposed additional fields with the stable application id so sessions cannot
// collide with another module using similar field names inside the hooked process.
private val FIELD_PREFIX = BuildConfig.APPLICATION_ID + ".hook."
internal val HOME_SESSION = FIELD_PREFIX + "home.session"
internal val GLOBAL_SESSION = FIELD_PREFIX + "global.session"
internal val DEVICE_SESSION = FIELD_PREFIX + "device.session"
internal val CONTACTS_SESSION = FIELD_PREFIX + "contacts.session"
internal val MMS_SESSION = FIELD_PREFIX + "mms.session"
internal val MMS_CHAT_SESSION = FIELD_PREFIX + "mms.chat.session"
internal val CONTACTS_RESCAN = FIELD_PREFIX + "contacts.rescan"
internal val CONTACTS_ADAPT_AT = FIELD_PREFIX + "contacts.adapt.at"
internal val CONTACTS_ADAPT_DIRTY = FIELD_PREFIX + "contacts.adapt.dirty"
internal val MMS_RESCAN = FIELD_PREFIX + "mms.rescan"
internal val MMS_ADAPT_AT = FIELD_PREFIX + "mms.adapt.at"
internal val MMS_ADAPT_DIRTY = FIELD_PREFIX + "mms.adapt.dirty"
// 联系人详情页容器背景的原值。
internal val CONTACTS_BG_SAVED = FIELD_PREFIX + "contacts.bg.saved"

internal val DEVICE_ACTIVE = FIELD_PREFIX + "device.active"
internal val ORIGINAL_TEXT_COLOR = FIELD_PREFIX + "original.text.color"
internal val GLOBAL_DIAGNOSTIC = FIELD_PREFIX + "global.diagnostic"
