package com.devterse.terselog.payment.service;

import com.devterse.terselog.payment.constants.PayType;
import com.devterse.terselog.payment.dto.ReqPayment;

public interface OldPaymentService  {

    void apprve(ReqPayment reqPayment);

    void cancel(ReqPayment reqPayment);

    void refund(ReqPayment reqPayment);

}
