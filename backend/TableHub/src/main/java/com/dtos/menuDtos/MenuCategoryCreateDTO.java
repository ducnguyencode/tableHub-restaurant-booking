package com.dtos.menuDtos;

import java.util.HashSet;
import java.util.Set;

import com.entities.MenuItem;
import com.entities.Restaurant;

public class MenuCategoryCreateDTO {
	private Long id;
	private Restaurant restaurant;
	private String name;
	private int sortOrder;
	private boolean isActive;

}
