package com.smartcallcenter.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartcallcenter.store.entity.Order;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface OrderMapper extends BaseMapper<Order> {
}
