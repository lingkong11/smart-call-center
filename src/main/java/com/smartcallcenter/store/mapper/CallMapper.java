package com.smartcallcenter.store.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartcallcenter.store.entity.CallRecord;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface CallMapper extends BaseMapper<CallRecord> {
}
