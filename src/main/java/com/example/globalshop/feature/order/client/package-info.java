/**
 * The client's copy of the order board.
 *
 * <p>挂单板在客户端的副本。
 *
 * <p>Kept so the market's grid can draw orders without a window of its own: the whole board arrives
 * in one packet, and that is what makes paging, sorting and searching possible without asking the
 * server again for each one.
 *
 * <p>它存在的意义是让市场的网格不必另开窗口就能画出挂单。整块板一次发过来 ——
 * 这正是分页、排序、搜索都不必再问服务端的原因。
 */
package com.example.globalshop.feature.order.client;
