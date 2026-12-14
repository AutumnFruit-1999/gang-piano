package com.gang.piano.domain

/**
 * 侧栏计数用：把一组曲目 id 跟"当前曲库里真实存在的 id"求交集再数个数。
 *
 * 收藏表（favorites）和练习记录（practice_states）是各自独立的存储，
 * 曲目被删除、或者版本升级换了 id 之后，脏 id 会一直留在里面。
 * 直接数它们的大小就会出现「侧栏收藏 1、点进去 0 首」这种自相矛盾。
 *
 * 放 domain 而不是 ui：它是纯集合运算，没有任何 Compose 依赖。
 *
 * @param ids 收藏 id 集合 / 练习记录 id 集合
 * @param libraryIds 当前曲库（catalog）里所有曲目的 id
 */
internal fun countInLibrary(
    ids: Collection<String>,
    libraryIds: Set<String>,
): Int = ids.toSet().count { it in libraryIds }
