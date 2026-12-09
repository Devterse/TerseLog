package com.devterse.terselog.payment.dto;

import com.devterse.terselog.payment.constants.PayType;
import lombok.Getter;

@Getter
public class ReqPayment {

    private PayType payType;
}
