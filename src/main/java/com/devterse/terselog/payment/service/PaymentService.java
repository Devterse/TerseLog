package com.devterse.terselog.payment.service;

import com.devterse.terselog.payment.constants.PayType;
import com.devterse.terselog.payment.dto.ReqPayment;

public interface PaymentService {
    void paymentApprove(ReqPayment reqPayment);

    void paymentCancel(ReqPayment reqPayment);

    void paymentRefund(ReqPayment reqPayment);

}
