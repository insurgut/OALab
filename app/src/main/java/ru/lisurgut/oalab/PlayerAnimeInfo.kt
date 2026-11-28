package ru.lisurgut.oalab

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun PlayerAnimeInfo(anime: Anime, episode: Int, episodeTitle: String?) {
    val (people, loading, failed, retry) = rememberCharacterCast(anime)
    var character by remember(anime.id) { mutableStateOf<HomeCharacter?>(null) }
    val scheme = MaterialTheme.colorScheme

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (anime.cover.isNotBlank()) {
                    Cover(anime.cover, Modifier.size(width = 46.dp, height = 62.dp).clip(RoundedCornerShape(9.dp)))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(anime.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (anime.originalTitle.isNotBlank() && anime.originalTitle != anime.title) {
                        Text(anime.originalTitle, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    }
                    val metadata = listOfNotNull(anime.year.takeIf { it > 0 }?.toString(), anime.format.takeIf { it.isNotBlank() })
                    if (metadata.isNotEmpty()) {
                        Text(metadata.joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = scheme.primary)
                    }
                }
            }
        }
        item {
            val current = listOfNotNull("Серия " + episode, episodeTitle?.takeIf { it.isNotBlank() })
            Text(current.joinToString(" · "), style = MaterialTheme.typography.bodyMedium)
        }
        if (anime.genres.isNotEmpty()) item {
            Text(anime.genres.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        }
        item {
            if (people.isNotEmpty()) {
                Text("Персонажи · " + people.size, style = MaterialTheme.typography.titleSmall)
            } else when {
                loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                failed -> TextButton(onClick = retry) { Text("Повторить загрузку персонажей") }
                else -> Text("Персонажей пока нет в каталоге", style = MaterialTheme.typography.bodySmall)
            }
        }
        items(people, key = { it.id }) { person ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button) { character = person }
                    .padding(vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CharacterFace(person, 42.dp)
                Column(Modifier.weight(1f)) {
                    Text(person.name, style = MaterialTheme.typography.bodyMedium)
                    val role = when (person.role) {
                        "Main" -> "Главный персонаж"
                        "Supporting" -> "Второстепенный персонаж"
                        else -> null
                    }
                    if (role != null) Text(role, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                }
            }
        }
        if (anime.description.isNotBlank()) {
            item {
                Text("Описание", style = MaterialTheme.typography.titleSmall)
                Text(anime.description, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
    }

    character?.let { person ->
        key(person.id) { CharacterSheet(person, onDismiss = { character = null }) }
    }
}
