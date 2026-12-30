package app.braindump

import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.braindump.ai.describe
import app.braindump.core.BadReplyException
import app.braindump.core.Category
import app.braindump.core.Sorter
import app.braindump.data.AppData
import app.braindump.data.Item
import app.braindump.data.Original
import app.braindump.data.Review
import app.braindump.model.InstalledModel
import app.braindump.model.ModelState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface Work {
    data object Idle : Work
    data object LoadingAi : Work
    data class Sorting(val part: Int, val total: Int) : Work
    data class Problem(val message: String) : Work
}

enum class Screen { DUMP, SAVED, DEBUG }

class MainViewModel(private val services: Services) : ViewModel() {
    private val store = services.store
    val data: StateFlow<AppData> = store.data
    val model: StateFlow<ModelState> = services.models.state

    var screen by mutableStateOf(Screen.DUMP)
    var work by mutableStateOf<Work>(Work.Idle)
        private set

    /** The text box. Every change also goes to the store, so it survives the app closing. */
    var draft by mutableStateOf(store.data.value.draft)
        private set

    private var job: Job? = null

    init {
        viewModelScope.launch {
            // Load the AI as soon as there is a model, so the first sort doesn't have to wait for it.
            services.models.state.collect { state ->
                if (state is ModelState.Ready) {
                    try {
                        services.ai.prepare(state.model)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        // Only noted here. Pressing "Sort it" tries again and shows the problem.
                        noteError("Loading the AI failed: ${e.describe()}")
                    }
                }
            }
        }
    }

    fun type(text: String) {
        draft = text
        store.update { it.copy(draft = text) }
        if (work is Work.Problem) work = Work.Idle
    }

    fun sort() {
        val ready = model.value as? ModelState.Ready ?: return
        val text = draft
        if (text.isBlank()) {
            work = Work.Problem("There's nothing to sort yet. Type something first!")
            return
        }
        job?.cancel()
        work = Work.LoadingAi
        job = viewModelScope.launch { sort(text, ready.model) }
    }

    private suspend fun sort(text: String, model: InstalledModel) {
        try {
            services.ai.prepare(model)
            val began = System.nanoTime()
            val result = Sorter(services.ai).sort(text) { part, total -> work = Work.Sorting(part, total) }
            val tookMs = (System.nanoTime() - began) / 1_000_000
            store.update { old ->
                old.copy(
                    review = Review(text, result.items.map { Item(it.category, it.text) }, result.leftOut),
                    debug = old.debug.copy(sortMs = tookMs),
                )
            }
            work = Work.Idle
        } catch (e: CancellationException) {
            throw e
        } catch (e: BadReplyException) {
            noteError("The AI's reply was rejected twice: ${e.problem}. Reply: ${e.reply.take(600)}")
            work = Work.Problem("The AI's answer didn't pass the checks, even after a second try. Your words are safe. Try again, or split them into smaller bits.")
        } catch (e: Exception) {
            noteError("Sorting failed: ${e.describe()}")
            work = Work.Problem("The AI hit a problem. Your words are safe. Try again, or open the debug screen to see what happened.")
        }
    }

    fun cancel() {
        job?.cancel()
        work = Work.Idle
    }

    fun dismissProblem() {
        work = Work.Idle
    }

    // Reviewing, before Save

    fun editItem(id: String, text: String) = changeReview { r ->
        r.copy(items = r.items.map { if (it.id == id) it.copy(text = text) else it })
    }

    fun moveItem(id: String, to: Category) = changeReview { r ->
        r.copy(items = r.items.map { if (it.id == id) it.copy(category = to) else it })
    }

    fun deleteItem(id: String) = changeReview { r -> r.copy(items = r.items.filterNot { it.id == id }) }

    fun addLeftOut(phrase: String) = changeReview { r ->
        r.copy(items = r.items + Item(Category.TODO, phrase.replaceFirstChar { it.uppercase() }), leftOut = r.leftOut - phrase)
    }

    private fun changeReview(change: (Review) -> Review) = store.update { it.copy(review = it.review?.let(change)) }

    fun save() {
        val review = store.data.value.review ?: return
        val items = review.items.filter { it.text.isNotBlank() }.map { it.copy(text = it.text.trim()) }
        // One update, so a crash can never leave the items saved but the original text gone.
        store.update {
            it.copy(
                draft = "",
                review = null,
                saved = it.saved + items,
                originals = it.originals + Original(review.original, System.currentTimeMillis()),
            )
        }
        draft = ""
        screen = Screen.SAVED
    }

    /** Throws away the sorted lists and goes back to the original text. */
    fun discardReview() = store.update { it.copy(review = null) }

    // Saved lists

    fun toggleDone(id: String) = store.update { data ->
        data.copy(saved = data.saved.map { if (it.id == id) it.copy(done = !it.done) else it })
    }

    fun deleteSaved(id: String) = store.update { data -> data.copy(saved = data.saved.filterNot { it.id == id }) }

    fun deleteOriginal(id: String) = store.update { data -> data.copy(originals = data.originals.filterNot { it.id == id }) }

    // The model

    fun onMobileData() = services.onMobileData()
    fun download() = services.models.download()
    fun stopDownload() = services.models.stop()
    fun chooseFile(uri: Uri) = services.models.chooseFile(uri)

    fun removeModel() {
        cancel()
        viewModelScope.launch {
            services.ai.unload()
            services.models.remove()
            store.update { it.copy(debug = it.debug.copy(loadMs = null, sortMs = null)) }
            screen = Screen.DUMP
        }
    }

    fun switchProcessor() {
        val ready = model.value as? ModelState.Ready
        cancel()
        store.update { it.copy(debug = it.debug.copy(useCpu = !it.debug.useCpu)) }
        viewModelScope.launch {
            try {
                if (ready != null) services.ai.prepare(ready.model)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                noteError("Loading the AI failed: ${e.describe()}")
            }
        }
    }

    fun modelName(): String = (model.value as? ModelState.Ready)?.model?.name ?: "No model installed"

    fun debugReport(): String = with(data.value.debug) {
        listOf(
            "Brain Dump ${BuildConfig.VERSION_NAME}",
            "Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}",
            "Model: ${modelName()}",
            "Running on: ${backend ?: "Not loaded"}",
            "Load time: ${seconds(loadMs)}",
            "Sorting time: ${seconds(sortMs)}",
            "Last error: ${lastError ?: "None"}",
        ).joinToString("\n")
    }

    private fun noteError(message: String) {
        store.update { it.copy(debug = it.debug.copy(lastError = message)) }
    }
}

fun seconds(ms: Long?): String = if (ms == null) "Not yet" else "%.1f seconds".format(ms / 1000.0)
