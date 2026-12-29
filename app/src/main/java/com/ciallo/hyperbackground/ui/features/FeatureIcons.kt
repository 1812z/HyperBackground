package com.ciallo.hyperbackground.ui.features

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.ciallo.hyperbackground.R
import com.ciallo.hyperbackground.ui.imageVector
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*

/** Reference Miuix icons shared by feature navigation and settings rows. */
internal fun featureIcon(@StringRes label: Int): ImageVector = when (label) {
    R.string.app_components -> MiuixIcons.Symbol.Widget.imageVector
    R.string.palette_enabled -> MiuixIcons.Symbol.ThemeCategories.imageVector
    R.string.bg_title -> MiuixIcons.Symbol.Wallpaper.imageVector
    R.string.random_background -> MiuixIcons.Symbol.Cycle.imageVector
    R.string.top_gradient -> MiuixIcons.Symbol.TopSplitScreen1.imageVector
    R.string.bottom_gradient -> MiuixIcons.Symbol.BottomSplitScreen1.imageVector
    R.string.feature_color_adjustment -> MiuixIcons.Symbol.Theme.imageVector
    R.string.settings_card_background -> MiuixIcons.Symbol.Layers.imageVector
    R.string.card_customization_title -> MiuixIcons.Symbol.Widget.imageVector
    R.string.app_scope_title -> MiuixIcons.Symbol.GridView.imageVector
    R.string.nav_settings -> MiuixIcons.Symbol.Settings.imageVector
    R.string.background_home -> MiuixIcons.Symbol.HomeScreen.imageVector
    R.string.background_contacts -> MiuixIcons.Symbol.Contacts.imageVector
    R.string.background_mms -> MiuixIcons.Symbol.Community.imageVector
    R.string.background_calendar -> MiuixIcons.Symbol.Date.imageVector
    R.string.device_card_title -> MiuixIcons.Symbol.MyDevice.imageVector
    R.string.device_info_title -> MiuixIcons.Symbol.Info.imageVector
    R.string.component_scope_title -> MiuixIcons.Symbol.GridView.imageVector
    R.string.one_background -> MiuixIcons.Symbol.Background.imageVector
    R.string.settings_theme -> MiuixIcons.Symbol.DisplayBrightness.imageVector
    R.string.text_color -> MiuixIcons.Symbol.EditSubtitle.imageVector
    R.string.contacts_surface_adapt -> MiuixIcons.Symbol.Contacts.imageVector
    R.string.contacts_dialpad_blur -> MiuixIcons.Symbol.Layers.imageVector
    R.string.contacts_dialpad_bg_mode -> MiuixIcons.Symbol.Image.imageVector
    R.string.top_blur -> MiuixIcons.Symbol.TopNavigation.imageVector
    R.string.top_clear -> MiuixIcons.Symbol.Show.imageVector
    R.string.bottom_gradient_enabled -> MiuixIcons.Symbol.BottomSplitScreen1.imageVector
    R.string.bottom_clear -> MiuixIcons.Symbol.Show.imageVector
    R.string.device_card_style -> MiuixIcons.Symbol.Theme.imageVector
    R.string.device_background_preload -> MiuixIcons.Symbol.Image.imageVector
    R.string.logo_mode_title -> MiuixIcons.Symbol.Thumbnail.imageVector
    R.string.logo_version_alignment -> MiuixIcons.Symbol.Tune.imageVector
    R.string.text_show_custom -> MiuixIcons.Symbol.Show.imageVector
    R.string.text_independent -> MiuixIcons.Symbol.Custom.imageVector
    R.string.text_position -> MiuixIcons.Symbol.FitToScreen.imageVector
    R.string.color_mode_logo -> MiuixIcons.Symbol.Theme.imageVector
    R.string.color_mode_version -> MiuixIcons.Symbol.NumeralSystemConversion.imageVector
    R.string.color_mode_text -> MiuixIcons.Symbol.EditSubtitle.imageVector
    R.string.device_info_enable -> MiuixIcons.Symbol.Info.imageVector
    R.string.component_group_card -> MiuixIcons.Symbol.GridView.imageVector
    R.string.component_standalone_card -> MiuixIcons.Symbol.Layers.imageVector
    R.string.component_miuix_compose -> MiuixIcons.Symbol.Layers.imageVector
    R.string.component_popup -> MiuixIcons.Symbol.AddWindow.imageVector
    R.string.component_bottom_sheet -> MiuixIcons.Symbol.DrawerListHandle.imageVector
    R.string.component_floating_bar -> MiuixIcons.Symbol.SmallWindow.imageVector
    R.string.component_floating_nav_bar -> MiuixIcons.Symbol.HomeButton.imageVector
    R.string.component_search -> MiuixIcons.Symbol.Search.imageVector
    R.string.component_top_bar_button -> MiuixIcons.Symbol.TopNavigation.imageVector
    R.string.top_button_background -> MiuixIcons.Symbol.Theme.imageVector
    R.string.component_global_wallpaper -> MiuixIcons.Symbol.Wallpaper.imageVector
    R.string.component_layout_cleanup -> MiuixIcons.Symbol.Hide.imageVector
    R.string.settings_card_dark_follows_light -> MiuixIcons.Symbol.Theme.imageVector
    R.string.settings_card_glass_highlight -> MiuixIcons.Symbol.Show.imageVector
    R.string.random_mode -> MiuixIcons.Symbol.Timer.imageVector
    R.string.random_source_type -> MiuixIcons.Symbol.CloudFill.imageVector
    R.string.api_address -> MiuixIcons.Symbol.Link.imageVector
    R.string.random_category -> MiuixIcons.Symbol.Tags.imageVector
    R.string.random_local_manage -> MiuixIcons.Symbol.Album1.imageVector
    R.string.random_local_clear -> MiuixIcons.Symbol.Delete.imageVector
    R.string.random_slots_title -> MiuixIcons.Symbol.GridView.imageVector
    R.string.settings_card_export -> MiuixIcons.Symbol.Share.imageVector
    R.string.settings_card_import -> MiuixIcons.Symbol.Import.imageVector
    R.string.settings_card_reset -> MiuixIcons.Symbol.Reset.imageVector
    R.string.settings_card_style -> MiuixIcons.Symbol.Theme.imageVector
    R.string.settings_card_soft_glass_customize -> MiuixIcons.Symbol.Tune.imageVector
    R.string.background_blur -> MiuixIcons.Symbol.Layers.imageVector
    R.string.background_global -> MiuixIcons.Symbol.Image.imageVector
    R.string.background_device -> MiuixIcons.Symbol.ScreenMirroring.imageVector
    R.string.background_mms_chat -> MiuixIcons.Symbol.Community.imageVector
    R.string.module_background -> MiuixIcons.Symbol.Image.imageVector
    R.string.group_logo -> MiuixIcons.Symbol.Thumbnail.imageVector
    R.string.group_background_image -> MiuixIcons.Symbol.Image.imageVector
    R.string.group_device_image -> MiuixIcons.Symbol.Device.imageVector
    else -> MiuixIcons.Symbol.Tune.imageVector
}
