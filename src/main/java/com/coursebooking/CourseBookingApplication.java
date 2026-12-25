package com.coursebooking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

/**
 * Điểm khởi chạy chính của hệ thống Đặt lịch làm thuê khóa học (Course Service Booking System).
 */
@SpringBootApplication
@ConfigurationPropertiesScan
public class CourseBookingApplication {

    public static void main(String[]args) {
        SpringApplication.run(CourseBookingApplication.class, args);
    }
}
