package com.gitpusher.app

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** One-tap switching between saved repositories, and the button that saves the current one. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Favorites(vm: MainViewModel) {
    if (vm.favorites.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        vm.favorites.forEach { name ->
            FilterChip(
                selected = name == vm.repo, onClick = { vm.pickRepo(name) }, enabled = !vm.busy,
                label = { Text("⁦$name⁩") }, leadingIcon = { Glyph(R.drawable.gh_star, size = 14.dp) },
            )
        }
    }
    val current = vm.repo.trim()
    if ('/' in current && !vm.newRepo) TextButton(onClick = { vm.toggleFavorite(current) }) {
        IconLabel(
            R.drawable.gh_star,
            if (current in vm.favorites) vm.t("إزالة من المفضلة", "Remove from favorites") else vm.t("حفظ في المفضلة", "Add to favorites"),
        )
    }
}
