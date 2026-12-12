/**
 * What the order board sends and receives.
 *
 * <p>挂单板收发的网络包。
 *
 * <p>Only an order's id crosses the wire for anything that changes it; who is allowed to do what is decided again on the server, against the order itself.
 *
 * <p>任何修改订单的操作在网络上只传一个编号；谁能做什么，在服务端对照订单本身重新判断一次。
 */
package com.example.globalshop.feature.order.net;
