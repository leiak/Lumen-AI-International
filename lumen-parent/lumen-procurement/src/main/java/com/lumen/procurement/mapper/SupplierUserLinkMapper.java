package com.lumen.procurement.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lumen.procurement.entity.SupplierUserLink;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/** 4.48 用户-供应商绑定 Mapper. */
@Mapper
public interface SupplierUserLinkMapper extends BaseMapper<SupplierUserLink> {

    @Select("SELECT COUNT(*) > 0 FROM sys_user_role ur JOIN sys_role r ON ur.role_id = r.id "
            + "WHERE ur.user_id = #{userId} AND r.code = 'supplier' AND r.deleted = 0")
    boolean hasSupplierRole(@Param("userId") Long userId);

    @Select("SELECT supplier_id FROM t_supplier_user_link "
            + "WHERE user_id = #{userId} AND deleted = 0 ORDER BY is_primary DESC, id ASC")
    List<Long> listSupplierIdsForUser(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) > 0 FROM t_supplier_user_link "
            + "WHERE user_id = #{userId} AND supplier_id = #{supplierId} AND deleted = 0")
    boolean userLinkedToSupplier(@Param("userId") Long userId, @Param("supplierId") Long supplierId);
}
