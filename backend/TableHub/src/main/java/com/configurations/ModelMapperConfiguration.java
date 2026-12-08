package com.configurations;

import org.modelmapper.ModelMapper;
import org.springframework.context.annotation.Bean;

import com.mapper.RestaurantMapper;

public class ModelMapperConfiguration {

	
	
	@Bean
	public ModelMapper modelMapper() {
		ModelMapper mapper = new ModelMapper();
		RestaurantMapper restaurantMapper = new RestaurantMapper();
		mapper.addMappings(restaurantMapper.info);
		return mapper;
	}
}
