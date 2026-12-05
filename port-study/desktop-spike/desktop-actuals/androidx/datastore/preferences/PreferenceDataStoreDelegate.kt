package androidx.datastore.preferences

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File
import kotlin.properties.ReadOnlyProperty

/**
 * Desktop stand-in for the Android-only `preferencesDataStore` delegate. The store itself is the
 * multiplatform datastore-preferences-core, the same code Android runs; only the file location differs.
 */
fun preferencesDataStore(
    name: String,
    corruptionHandler: ReplaceFileCorruptionHandler<Preferences>? = null,
    produceMigrations: (Context) -> List<DataMigration<Preferences>> = { emptyList() },
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
): ReadOnlyProperty<Context, DataStore<Preferences>> {
    var instance: DataStore<Preferences>? = null
    return ReadOnlyProperty { context, _ ->
        instance ?: synchronized(context) {
            instance ?: PreferenceDataStoreFactory.create(
                corruptionHandler = corruptionHandler,
                migrations = produceMigrations(context),
                scope = scope
            ) { File(context.filesDir, "datastore/$name.preferences_pb") }.also { instance = it }
        }
    }
}
