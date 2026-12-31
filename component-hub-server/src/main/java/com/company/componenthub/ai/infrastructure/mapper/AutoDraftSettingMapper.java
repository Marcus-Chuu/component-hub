package com.company.componenthub.ai.infrastructure.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/**
 * description : 自动草稿定时扫描开关的数据访问接口，配置表只有固定主键为 1 的一行
 */
@Mapper
public interface AutoDraftSettingMapper {

    /**
     * description : 查询当前开关状态
     *
     * @return 开关状态，配置行不存在时返回 null
     */
    Boolean findEnabled();

    /** 尚未配置时返回 null，由扫描服务读取部署默认值。 */
    String findOverwrite();

    /** 保存同名组件策略，保持定时开关不变。 */
    int updateOverwrite(@Param("policy") String policy, @Param("userId") Long userId);

    /**
     * description : 初始化开关配置行
     *
     * @param enabled 初始状态
     * @param userId 操作用户主键
     * @return 受影响行数
     */
    int seed(@Param("enabled") boolean enabled, @Param("userId") Long userId);

    /**
     * description : 更新开关状态
     *
     * @param enabled 目标状态
     * @param userId 操作用户主键
     * @return 受影响行数，配置行不存在时为 0
     */
    int updateEnabled(@Param("enabled") boolean enabled, @Param("userId") Long userId);
}
