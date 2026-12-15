package com.sam.cinema

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Modifier
import com.sam.cinema.ui.C
import com.sam.cinema.ui.CategoriesScreen
import com.sam.cinema.ui.FolderScreen
import com.sam.cinema.ui.HomeScreen
import com.sam.cinema.ui.SamTheme
import com.sam.cinema.ui.SearchScreen
import com.sam.cinema.ui.fullScreen

sealed interface Route {
    data object Home : Route
    data object Search : Route
    data object Categories : Route
    data class Folder(val url: String, val name: String) : Route {
        /** Remembered while this screen is in the back stack (scroll, chosen year, last opened card). */
        val gridState = androidx.compose.foundation.lazy.grid.LazyGridState()
        var chip: String? = null
        var lastFocus: String? = null
    }
}

class Nav(private val stack: SnapshotStateList<Route>) {
    fun go(r: Route) { stack.add(r) }
    fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    fun home() { while (stack.size > 1) stack.removeAt(stack.lastIndex) }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        fullScreen()
        setContent { SamTheme { App() } }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) fullScreen()
    }
}

@Composable
private fun App() {
    val stack = remember { mutableStateListOf<Route>(Route.Home) }
    val nav = remember { Nav(stack) }
    BackHandler(enabled = stack.size > 1) { nav.back() }
    Box(Modifier.fillMaxSize().background(C.bg)) {
        val route = stack.last()
        key(stack.size, route) {
            when (route) {
                Route.Home -> HomeScreen(nav)
                Route.Search -> SearchScreen(nav)
                Route.Categories -> CategoriesScreen(nav)
                is Route.Folder -> FolderScreen(route, nav)
            }
        }
        com.sam.cinema.ui.UpdatePrompt()
    }
}
