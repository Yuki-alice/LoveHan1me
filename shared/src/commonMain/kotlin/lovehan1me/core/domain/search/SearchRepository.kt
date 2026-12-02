package lovehan1me.core.domain.search

import kotlinx.coroutines.flow.Flow
import lovehan1me.core.domain.model.HanimeInfo
import lovehan1me.core.domain.model.SearchFilterSnapshot

data class SearchHistoryEntry(val id: Int, val query: String)

internal data class AdvancedSearchHistoryEntry(val id: Long, val filters: SearchFilterSnapshot)

internal interface SearchRepository {
    fun observeHistory(keyword: String?): Flow<List<SearchHistoryEntry>>
    suspend fun saveQuery(query: String)
    suspend fun deleteQuery(entry: SearchHistoryEntry)
    suspend fun deleteByKeyword(query: String)
    fun observeAdvancedHistory(): Flow<List<AdvancedSearchHistoryEntry>>
    suspend fun saveAdvancedSearch(filters: SearchFilterSnapshot)
    suspend fun deleteAdvancedSearch(id: Long)
    suspend fun markWatched(items: List<HanimeInfo>): List<HanimeInfo>
}
