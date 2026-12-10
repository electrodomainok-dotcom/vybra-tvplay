package com.vybra.tvplay.data.db

import com.vybra.tvplay.data.DisplayNames
import com.vybra.tvplay.data.Channel
import com.vybra.tvplay.data.ContentType

fun ChannelEntity.toDomain(): Channel = Channel(
    id = id,
    name = DisplayNames.clean(name),
    logoUrl = logoUrl,
    groupTitle = groupTitle,
    streamUrl = streamUrl,
    epgChannelId = epgChannelId,
    type = runCatching { ContentType.valueOf(type) }.getOrDefault(ContentType.TV),
    archiveDays = archiveDays,
    genero = genero,
)

fun Channel.toEntity(
    sortIndex: Int,
    addedAt: Long = 0L,
): ChannelEntity = ChannelEntity(
    id = id,
    name = name,
    logoUrl = logoUrl,
    groupTitle = groupTitle,
    streamUrl = streamUrl,
    epgChannelId = epgChannelId,
    sortIndex = sortIndex,
    type = type.name,
    addedAt = addedAt,
    archiveDays = archiveDays,
    genero = genero,
)
