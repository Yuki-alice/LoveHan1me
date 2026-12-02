package lovehan1me.data.search

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.SearchFilterSnapshot
import lovehan1me.core.domain.search.AdvancedSearchHistoryEntry
import lovehan1me.core.domain.search.SearchHistoryEntry
import lovehan1me.core.domain.search.SearchRepository
import lovehan1me.core.domain.source.SiteId
import lovehan1me.core.platform.ioDispatcher
import lovehan1me.data.DatabaseRepo
import lovehan1me.data.SettingsRepository
import lovehan1me.data.database.entity.SearchHistoryEntity
import lovehan1me.data.database.entity.toSnapshot
import lovehan1me.site.hanime1.HanimeAdvancedSearchRepo
import lovehan1me.site.hanime1.HanimeAdvancedSearchRepo.toSearchOptionSet

internal class DefaultSearchRepository(private val siteId: SiteId) : SearchRepository {
    override fun observeHistory(keyword: String?) = DatabaseRepo.SearchHistory.loadAll(keyword)
        .map { histories -> histories.map { SearchHistoryEntry(it.id, it.query) } }
        .flowOn(ioDispatcher)

    override suspend fun saveQuery(query: String) {
        DatabaseRepo.SearchHistory.insert(SearchHistoryEntity(query))
    }

    override suspend fun deleteQuery(entry: SearchHistoryEntry) {
        DatabaseRepo.SearchHistory.delete(SearchHistoryEntity(entry.query, entry.id))
    }

    override suspend fun deleteByKeyword(query: String) {
        DatabaseRepo.SearchHistory.deleteByKeyword(query)
    }

    override fun observeAdvancedHistory() = HanimeAdvancedSearchRepo.getSearchHistories()
        .map { histories -> histories.map { AdvancedSearchHistoryEntry(it.id, it.toSnapshot()) } }
        .flowOn(ioDispatcher)

    override suspend fun saveAdvancedSearch(filters: SearchFilterSnapshot) {
        val tags = filters.tags.orEmpty().toSearchOptionSet()
        val brands = filters.brands.orEmpty().toSearchOptionSet()
        val alreadySaved = HanimeAdvancedSearchRepo.getSearchHistories(limit = 10).first().any {
            it.query == filters.query && it.genre == filters.genre && it.sort == filters.sort &&
                it.broad == filters.broad && it.date == filters.date && it.duration == filters.duration &&
                it.tags?.toSearchOptionSet() == tags && it.brands?.toSearchOptionSet() == brands
        }
        if (!alreadySaved) {
            HanimeAdvancedSearchRepo.saveSearch(
                query = filters.query,
                genre = filters.genre,
                sort = filters.sort,
                broad = filters.broad,
                date = filters.date,
                duration = filters.duration,
                tags = tags,
                brands = brands,
            )
        }
    }

    override suspend fun deleteAdvancedSearch(id: Long) {
        HanimeAdvancedSearchRepo.deleteHistory(id)
    }

    override suspend fun markWatched(items: List<HanimeInfo>): List<HanimeInfo> {
        if (!SettingsRepository.showPlayedIndicator || items.isEmpty()) return items
        val watched = withContext(ioDispatcher) {
            DatabaseRepo.WatchHistory.getWatched(siteId, items.map(HanimeInfo::videoCode)).toSet()
        }
        return items.map { it.copy(watched = it.videoCode in watched) }
    }
}
