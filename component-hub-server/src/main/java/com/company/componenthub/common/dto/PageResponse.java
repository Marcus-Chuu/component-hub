package com.company.componenthub.common.dto;

import java.util.List;

/**
 * description : 通用分页响应
 *
 * @param records 当前页数据
 * @param pageNo 页码
 * @param pageSize 每页条数
 * @param total 总数
 */
public record PageResponse<T>(List<T> records, int pageNo, int pageSize, long total) {

    public PageResponse {
        records = List.copyOf(records);
    }
}
