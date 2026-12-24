package com.ljn.erp.datasource.mappers;

import com.ljn.erp.datasource.entities.Person;
import com.ljn.erp.datasource.entities.PersonExample;
import org.apache.ibatis.annotations.Param;

import java.util.Date;
import java.util.List;

public interface PersonMapperEx {

    List<Person> selectByConditionPerson(
            @Param("name") String name,
            @Param("type") String type);

    int batchDeletePersonByIds(@Param("ids") String ids[]);
}