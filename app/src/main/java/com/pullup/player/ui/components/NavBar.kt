package com.pullup.player.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pullup.player.ui.theme.PullTheme

private data class NavItem(val page: Int, val label: String, val icon: String)

private val NAV_ITEMS = listOf(
    NavItem(0, "首页", "home"),
    NavItem(1, "搜索", "search"),
    NavItem(2, "音乐库", "library"),
    NavItem(3, "设置", "settings"),
)

/** Four primary destinations using the standard Material 3 NavigationBar pattern. */
@Composable
fun PullNavBar(current: Int, onSelect: (Int) -> Unit) {
    val c = PullTheme.colors
    NavigationBar(
        modifier = Modifier.fillMaxWidth(),
        containerColor = c.surface,
        contentColor = c.text,
        tonalElevation = 3.dp,
        windowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        NAV_ITEMS.forEach { item ->
            val selected = item.page == current
            NavigationBarItem(
                selected = selected,
                onClick = { onSelect(item.page) },
                icon = {
                    IconAsset(
                        name = item.icon,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else c.textDim,
                        modifier = Modifier.size(24.dp),
                        ratio = 0.92f,
                    )
                },
                label = {
                    Text(
                        item.label,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelMedium,
                    )
                },
                alwaysShowLabel = true,
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.onSurface,
                    indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                    unselectedIconColor = c.textDim,
                    unselectedTextColor = c.textDim,
                ),
            )
        }
    }
}
