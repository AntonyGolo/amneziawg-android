package org.amnezia.awg.activity

import android.content.Context
import org.amnezia.awg.R
import org.amnezia.awg.util.GoloAiAccount

data class MenuEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val iconRes: Int,
    val target: Class<*>,
    val permissions: List<String> = emptyList(),
)

/**
 * Единый список разделов приложения: единственный источник для меню.
 * Показывается в одном месте — листе меню (MenuSheet).
 */
object MenuItems {
    fun build(context: Context, includeMain: Boolean): List<MenuEntry> {
        val entries = ArrayList<MenuEntry>()

        fun add(entry: MenuEntry) {
            if (entry.permissions.isNotEmpty() &&
                entry.permissions.none { GoloAiAccount.hasPermission(context, it) }
            ) return
            entries.add(entry)
        }

        if (includeMain) {
            add(
                MenuEntry(
                    "main", "Главная", "Туннели и подключение",
                    R.drawable.ic_menu_home, MainActivity::class.java
                )
            )
        }
        add(
            MenuEntry(
                "plans", "Тарифы и функции", "Пакеты, лимиты, оплата",
                R.drawable.ic_plans, PlansActivity::class.java
            )
        )
        add(
            MenuEntry(
                "routers", "Роутеры", "Локальная привязка и доступ из любой сети",
                R.drawable.ic_router, RoutersActivity::class.java
            )
        )
        add(
            MenuEntry(
                "account", "Аккаунт", "Вход, подписка и VPN-ключ",
                R.drawable.ic_account, AccountActivity::class.java
            )
        )
        add(
            MenuEntry(
                "app_settings", "Настройки приложения", "Туннели, автозапуск, обновления",
                R.drawable.ic_menu_gear, SettingsActivity::class.java
            )
        )
        add(
            MenuEntry(
                "dashboard", "Dashboard", "Сводка по серверу и клиентам",
                R.drawable.ic_menu_dashboard, DashboardActivity::class.java,
                listOf("dashboard:view")
            )
        )
        add(
            MenuEntry(
                "devices", "Devices", "Устройства и сессии",
                R.drawable.ic_menu_devices, DevicesActivity::class.java,
                listOf("device:view")
            )
        )
        add(
            MenuEntry(
                "users", "Users", "Пользователи и права",
                R.drawable.ic_menu_users, UsersActivity::class.java,
                listOf("users:manage")
            )
        )
        add(
            MenuEntry(
                "builder", "Builder", "Сборка конфигураций",
                R.drawable.ic_menu_builder, BuilderActivity::class.java,
                listOf("builder:access")
            )
        )
        add(
            MenuEntry(
                "site_settings", "Settings", "Настройки сайта и шлюзов",
                R.drawable.ic_menu_sliders, SiteSettingsActivity::class.java,
                listOf("settings:view")
            )
        )
        add(
            MenuEntry(
                "logs", "Logs", "Журнал событий",
                R.drawable.ic_menu_logs, LogsActivity::class.java,
                listOf("logs:view")
            )
        )
        add(
            MenuEntry(
                "vpn", "VPN Panel", "Ключи, пиры и доступы",
                R.drawable.ic_menu_vpn, VpnPanelActivity::class.java,
                listOf("vpn:access", "vpn:keys")
            )
        )
        add(
            MenuEntry(
                "vms", "Видеонаблюдение", "Камеры и записи",
                R.drawable.ic_menu_vms, VmsActivity::class.java,
                listOf("vms:access")
            )
        )
        add(
            MenuEntry(
                "payments", "Payments", "Платежи и заявки",
                R.drawable.ic_menu_payments, PaymentsActivity::class.java,
                listOf("payments:manage")
            )
        )
        return entries
    }
}
