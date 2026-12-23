package org.example.controller;

import org.example.entity.Course;
import org.example.repository.CourseRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/course")
@CrossOrigin
public class CourseController {

    @Autowired
    private CourseRepository courseRepository;

    @GetMapping("/list")
    public List<Course> getAllCourses() {
        return courseRepository.findAll();
    }

    @PostMapping("/add")
    public Course addCourse(@RequestBody Course course) {
        if (course.getCourseName() == null || course.getCourseName().trim().isEmpty()) {
            throw new RuntimeException("课程名称不能为空");
        }
        String name = course.getCourseName().trim();
        return courseRepository.findByCourseName(name).orElseGet(() -> {
            Course c = new Course();
            c.setCourseName(name);
            c.setTeacherId(course.getTeacherId() != null ? course.getTeacherId() : 0L);
            return courseRepository.save(c);
        });
    }
}