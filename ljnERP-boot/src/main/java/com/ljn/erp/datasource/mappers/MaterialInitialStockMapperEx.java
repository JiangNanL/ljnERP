package com.ljn.erp.datasource.mappers;

import com.ljn.erp.datasource.entities.MaterialCurrentStock;
import com.ljn.erp.datasource.entities.MaterialInitialStock;
import com.ljn.erp.datasource.entities.MaterialInitialStockExample;
import org.apache.ibatis.annotations.Param;

import java.util.List;

public interface MaterialInitialStockMapperEx {

    int batchInsert(List<MaterialInitialStock> list);

    List<MaterialInitialStock> getInitialStockMapByIdList(
            @Param("materialIdList") List<Long> materialIdList);

    List<MaterialInitialStock> getListExceptZero();

    void batchDeleteByDepots(@Param("ids") String ids[]);
}