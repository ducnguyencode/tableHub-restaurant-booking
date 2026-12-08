package com.mapper;

import org.modelmapper.AbstractConverter;
import org.modelmapper.Converter;
import org.modelmapper.PropertyMap;

import com.dtos.restaurantDtos.RestaurantCreateDTO;
import com.dtos.restaurantDtos.RestaurantInfoDTO;
import com.entities.Brand;
import com.entities.Restaurant;

public class RestaurantMapper {

	public PropertyMap<Restaurant, RestaurantInfoDTO> info = new PropertyMap<Restaurant, RestaurantInfoDTO>() {

		@Override
		protected void configure() {
			map().setName(source.getName());
			map().setBrandName(source.getBrand().getName());
			map().setSlug(source.getSlug());
			map().setDescription(source.getDescription());
			map().setAddress(source.getAddress());
			map().setDistrict(source.getDistrict());
			map().setCity(source.getCity());
			map().setPhone(source.getPhone());
			map().setCuisineType(source.getCuisineType());
			map().setPriceMin(source.getPriceMin());
			map().setPriceMax(source.getPriceMax());
			map().setSlotStepMinutes(source.getSlotStepMinutes());
			map().setEstimatedTurnMinutes(source.getEstimatedTurnMinutes());
			map().setShowTurnLimitNote(source.isShowTurnLimitNote());
			map().setMinAdvanceMinutes(source.getMinAdvanceMinutes());
			map().setMaxAdvanceDays(source.getMaxAdvanceDays());
			map().setFreeCancelCutoffMinutes(source.getFreeCancelCutoffMinutes());
			map().setGracePeriodMinutes(source.getGracePeriodMinutes());
			map().setConfirmationMode(source.getConfirmationMode());
			map().setDepositPolicy(source.getDepositPolicy());
			map().setDepositMinGuests(source.getDepositMinGuests());
			map().setDepositAmountType(source.getDepositAmountType());
			map().setDepositValue(source.getDepositValue());
			map().setBankCode(source.getBankCode());
			map().setBankAccountNo(source.getBankAccountNo());
			map().setBankAccountName(source.getBankAccountName());
			map().setAvgRating(source.getAvgRating());
			map().setReviewCount(source.getReviewCount());
			map().setStatus(source.getStatus());
			map().setStatusReason(source.getStatusReason());
		}
	};

	Converter<Long, Brand> brandIdConverter = new AbstractConverter<Long, Brand>() {

		@Override
		protected Brand convert(Long brandId) {
			if (brandId == null) {
				return null;
			}
			Brand brand = new Brand();
			brand.setId(brandId);
			return brand;
		}
	};

	public PropertyMap<RestaurantCreateDTO, Restaurant> create = new PropertyMap<RestaurantCreateDTO, Restaurant>() {

		@Override
		protected void configure() {
			// TODO Auto-generated method stub
			map().setName(source.getName());
			using(brandIdConverter).map(source.getBrandId(), destination.getBrand());
			map().setSlug(source.getSlug());
			map().setDescription(source.getDescription());
			map().setAddress(source.getAddress());
			map().setDistrict(source.getDistrict());
			map().setCity(source.getCity());
			map().setPhone(source.getPhone());
			map().setCuisineType(source.getCuisineType());
			map().setPriceMin(source.getPriceMin());
			map().setPriceMax(source.getPriceMax());
			map().setSlotStepMinutes(source.getSlotStepMinutes());
			map().setEstimatedTurnMinutes(source.getEstimatedTurnMinutes());
			map().setShowTurnLimitNote(source.isShowTurnLimitNote());
			map().setMinAdvanceMinutes(source.getMinAdvanceMinutes());
			map().setMaxAdvanceDays(source.getMaxAdvanceDays());
			map().setFreeCancelCutoffMinutes(source.getFreeCancelCutoffMinutes());
			map().setGracePeriodMinutes(source.getGracePeriodMinutes());
			map().setConfirmationMode(source.getConfirmationMode());
			map().setDepositPolicy(source.getDepositPolicy());
			map().setDepositMinGuests(source.getDepositMinGuests());
			map().setDepositAmountType(source.getDepositAmountType());
			map().setDepositValue(source.getDepositValue());
			map().setBankCode(source.getBankCode());
			map().setBankAccountNo(source.getBankAccountNo());
			map().setBankAccountName(source.getBankAccountName());
			map().setAvgRating(source.getAvgRating());
			map().setReviewCount(source.getReviewCount());
		}
	};
}
