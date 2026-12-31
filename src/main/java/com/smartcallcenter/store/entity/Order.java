package com.smartcallcenter.store.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;

@TableName("orders")
public class Order {

    @TableId(value = "order_no", type = IdType.INPUT)
    private String orderNo;
    private String customerPhone;
    private String status;
    private BigDecimal amount;
    private String product;
    private String eta;

    public String getOrderNo() { return orderNo; }
    public void setOrderNo(String orderNo) { this.orderNo = orderNo; }
    public String getCustomerPhone() { return customerPhone; }
    public void setCustomerPhone(String customerPhone) { this.customerPhone = customerPhone; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public String getProduct() { return product; }
    public void setProduct(String product) { this.product = product; }
    public String getEta() { return eta; }
    public void setEta(String eta) { this.eta = eta; }
}
