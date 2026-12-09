package com.devterse.terselog.payment.process;

import com.devterse.terselog.payment.constants.PayType;

public interface PaymentProcess {
    PayType getType();

    void approve();

    void cancel();

    void refund();
}