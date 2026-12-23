package org.example.service;

import com.alibaba.excel.EasyExcel;
import jakarta.servlet.http.HttpServletResponse;
import org.example.dto.ScoreExportDTO;
import org.example.entity.*;
import org.example.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ExamService {

    private final ExamRepository examRepository;
    private final QuestionRepository questionRepository;
    private final AnswerRecordRepository answerRecordRepository;
    private final ScoreRecordRepository scoreRecordRepository;
    private final UserRepository userRepository;
    private final PaperRepository paperRepository;
    private final ExamSessionRepository examSessionRepository;
    private final ExamSeatRepository examSeatRepository;

    // 按学生维度做细粒度串行化，避免同一学生并发交卷/保存/进入考试产生脏数据（单机实例内有效）
    private final ConcurrentHashMap<Long, Object> studentLocks = new ConcurrentHashMap<>();

    private Object lockForStudent(Long studentId) {
        return studentLocks.computeIfAbsent(studentId, k -> new Object());
    }

    private Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).longValue();
        try {
            return Long.parseLong(String.valueOf(o));
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isObjective(Question q) {
        String t = q.getType();
        return "SINGLE".equals(t) || "MULTIPLE".equals(t) || "JUDGE".equals(t);
    }

    private boolean isSubjective(Question q) {
        String t = q.getType();
        return "BLANK".equals(t) || "ESSAY".equals(t);
    }

    private Map<Long, Question> loadQuestionMap(Long examId) {
        Map<Long, Question> map = new HashMap<>();
        for (Question q : getExamQuestions(examId)) {
            map.put(q.getId(), q);
        }
        return map;
    }

    public List<Exam> getAllExams(Long studentId) {
        List<Exam> all = examRepository.findAll();
        if (studentId == null) return all;
        User student = userRepository.findById(studentId).orElse(null);
        if (student == null || student.getClassName() == null || student.getClassName().isBlank()) {
            return all;
        }
        return all.stream()
                .filter(e -> student.getClassName().equals(e.getClassName()))
                .collect(Collectors.toList());
    }

    public List<Map<String, Object>> getExamListForStudent(Long studentId) {
        ExamSession activeSession = examSessionRepository.findByStudentId(studentId).orElse(null);
        if (activeSession != null) {
            doTerminate(activeSession.getExamId(), studentId, "考试中断/离开考试页面，系统自动终止");
        }

        List<Exam> exams = getAllExams(studentId);
        // 一次性批量取座位与成绩，避免对每场考试逐条查询（N+1）
        Map<Long, ExamSeat> seatMap = examSeatRepository.findByStudentId(studentId).stream()
                .collect(Collectors.toMap(ExamSeat::getExamId, s -> s, (a, b) -> a));
        Map<Long, ScoreRecord> scoreMap = scoreRecordRepository.findByStudentId(studentId).stream()
                .collect(Collectors.toMap(ScoreRecord::getExamId, s -> s, (a, b) -> a));

        List<Map<String, Object>> result = new ArrayList<>();
        for (Exam e : exams) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getId());
            m.put("courseId", e.getCourseId());
            m.put("paperId", e.getPaperId());
            m.put("examName", e.getExamName());
            m.put("startTime", e.getStartTime());
            m.put("endTime", e.getEndTime());
            m.put("className", e.getClassName());
            m.put("examCode", e.getExamCode());
            m.put("status", e.getStatus());

            ExamSeat seat = seatMap.get(e.getId());
            if (seat != null) {
                m.put("ticketNo", seat.getTicketNo());
                m.put("seatNo", seat.getSeatNo());
                m.put("building", seat.getBuilding());
                m.put("floor", seat.getFloor());
                m.put("room", seat.getRoom());
                m.put("fullLocation", seat.getFullLocation());
            } else {
                m.put("ticketNo", null);
                m.put("seatNo", null);
                m.put("fullLocation", "待分配");
            }

            ScoreRecord sr = scoreMap.get(e.getId());
            boolean submitted = sr != null && Boolean.TRUE.equals(sr.getSubmitted());
            m.put("submitted", submitted);

            result.add(m);
        }
        return result;
    }

    public List<Map<String, Object>> getStudentAllScores(Long studentId) {
        List<ScoreRecord> records = scoreRecordRepository.findByStudentId(studentId);
        // 批量取考试名称，避免逐条查询
        Set<Long> examIds = records.stream().map(ScoreRecord::getExamId).collect(Collectors.toSet());
        Map<Long, Exam> examMap = examRepository.findAllById(examIds).stream()
                .collect(Collectors.toMap(Exam::getId, e -> e));

        List<Map<String, Object>> result = new ArrayList<>();
        for (ScoreRecord s : records) {
            Exam exam = examMap.get(s.getExamId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("examId", s.getExamId());
            m.put("examName", exam != null ? exam.getExamName() : ("考试#" + s.getExamId()));
            m.put("studentId", s.getStudentId());
            m.put("objectiveScore", s.getObjectiveScore());
            m.put("subjectiveScore", s.getSubjectiveScore());
            m.put("totalScore", s.getTotalScore());
            m.put("isPublished", s.getIsPublished());
            m.put("submitted", s.getSubmitted());
            m.put("adjustReason", s.getAdjustReason());
            result.add(m);
        }
        return result;
    }

    public Map<String, Object> getStudentExamDetail(Long examId, Long studentId) {
        Exam exam = examRepository.findById(examId).orElseThrow(() -> new RuntimeException("考试不存在"));
        ScoreRecord sr = scoreRecordRepository.findByExamIdAndStudentId(examId, studentId)
                .orElseThrow(() -> new RuntimeException("暂无该场考试的成绩记录"));
        if (!Boolean.TRUE.equals(sr.getIsPublished())) {
            throw new RuntimeException("该场考试成绩尚未发布，暂不能查看详情");
        }

        List<Question> questions = getExamQuestions(examId);
        List<AnswerRecord> answers = answerRecordRepository.findByExamIdAndStudentId(examId, studentId);
        Map<Long, AnswerRecord> ansMap = answers.stream()
                .collect(Collectors.toMap(AnswerRecord::getQuestionId, a -> a, (a, b) -> a));

        int totalPossibleScore = questions.stream()
                .mapToInt(q -> q.getScore() == null ? 0 : q.getScore()).sum();

        List<Map<String, Object>> questionDetails = new ArrayList<>();
        int index = 1;
        for (Question q : questions) {
            AnswerRecord ar = ansMap.get(q.getId());
            int maxScore = q.getScore() == null ? 0 : q.getScore();
            String stuAns = ar != null && ar.getStudentAnswer() != null ? ar.getStudentAnswer() : "";
            int earned = ar != null && ar.getScore() != null ? ar.getScore() : 0;
            boolean objective = List.of("SINGLE", "MULTIPLE", "JUDGE").contains(q.getType());
            boolean correct = objective && isCorrect(q, stuAns);

            Map<String, Object> qm = new LinkedHashMap<>();
            qm.put("index", index++);
            qm.put("questionId", q.getId());
            qm.put("type", q.getType());
            qm.put("objective", objective);
            qm.put("content", q.getContent());
            qm.put("options", q.getOptions());
            qm.put("standardAnswer", q.getAnswer());
            qm.put("tags", q.getTags());
            qm.put("difficulty", q.getDifficulty());
            qm.put("maxScore", maxScore);
            qm.put("studentAnswer", stuAns);
            qm.put("score", earned);
            qm.put("correct", correct);
            questionDetails.add(qm);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("examId", exam.getId());
        result.put("examName", exam.getExamName());
        result.put("startTime", exam.getStartTime());
        result.put("endTime", exam.getEndTime());
        result.put("className", exam.getClassName());
        result.put("studentId", studentId);
        result.put("objectiveScore", sr.getObjectiveScore());
        result.put("subjectiveScore", sr.getSubjectiveScore());
        result.put("totalScore", sr.getTotalScore());
        result.put("totalPossibleScore", totalPossibleScore);
        result.put("isPublished", sr.getIsPublished());
        result.put("adjustReason", sr.getAdjustReason());
        result.put("questions", questionDetails);
        return result;
    }

    public List<Map<String, Object>> getClassScores(Long examId) {
        List<ScoreRecord> records = scoreRecordRepository.findByExamId(examId);
        Set<Long> studentIds = records.stream().map(ScoreRecord::getStudentId).collect(Collectors.toSet());
        Map<Long, User> userMap = userRepository.findAllById(studentIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));

        List<Map<String, Object>> result = new ArrayList<>();
        for (ScoreRecord s : records) {
            User u = userMap.get(s.getStudentId());
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("examId", s.getExamId());
            m.put("studentId", s.getStudentId());
            m.put("studentName", u != null ? u.getRealName() : "未知学生");
            m.put("username", u != null ? u.getUsername() : "");
            m.put("objectiveScore", s.getObjectiveScore());
            m.put("subjectiveScore", s.getSubjectiveScore());
            m.put("totalScore", s.getTotalScore());
            m.put("isPublished", s.getIsPublished());
            m.put("submitted", s.getSubmitted());
            m.put("adjustReason", s.getAdjustReason());
            result.add(m);
        }
        return result;
    }

    public List<Question> getExamQuestions(Long examId) {
        Exam exam = examRepository.findById(examId).orElseThrow(() -> new RuntimeException("考试不存在"));
        Paper paper = paperRepository.findById(exam.getPaperId()).orElseThrow(() -> new RuntimeException("试卷不存在"));
        if (paper.getQuestionIds() == null || paper.getQuestionIds().isBlank()) {
            return Collections.emptyList();
        }
        List<Long> questionIds = new ArrayList<>();
        for (String idStr : paper.getQuestionIds().split(",")) {
            if (idStr != null && !idStr.trim().isEmpty()) {
                questionIds.add(Long.parseLong(idStr.trim()));
            }
        }
        List<Question> fetched = questionRepository.findAllById(questionIds);
        Map<Long, Question> qMap = fetched.stream().collect(Collectors.toMap(Question::getId, q -> q));
        List<Question> ordered = new ArrayList<>();
        for (Long id : questionIds) {
            Question q = qMap.get(id);
            if (q != null) ordered.add(q);
        }
        return ordered;
    }

    public Map<String, Object> getPaperDetail(Long examId) {
        Exam exam = examRepository.findById(examId).orElseThrow(() -> new RuntimeException("考试不存在"));
        List<Question> questions = getExamQuestions(examId);
        int totalScore = questions.stream().mapToInt(q -> q.getScore() == null ? 0 : q.getScore()).sum();

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("examId", exam.getId());
        map.put("examName", exam.getExamName());
        map.put("startTime", exam.getStartTime());
        map.put("endTime", exam.getEndTime());
        map.put("className", exam.getClassName());
        map.put("examCode", exam.getExamCode());
        map.put("totalScore", totalScore);
        map.put("questions", questions);
        return map;
    }

    public List<Question> getSubjectiveQuestions(Long examId) {
        return getExamQuestions(examId).stream()
                .filter(q -> List.of("ESSAY", "BLANK").contains(q.getType()))
                .collect(Collectors.toList());
    }

    public Exam createAndPublishExam(Long courseId, String examName, LocalDateTime start, LocalDateTime end,
                                     String className, List<Long> questionIds) {
        return createAndPublishExam(courseId, examName, start, end, className, questionIds,
                "功德楼", "第二层", "205班");
    }

    @Transactional
    public Exam createAndPublishExam(Long courseId, String examName, LocalDateTime start, LocalDateTime end,
                                     String className, List<Long> questionIds,
                                     String building, String floor, String room) {
        if (questionIds == null || questionIds.isEmpty()) {
            throw new RuntimeException("题目列表不能为空");
        }
        List<Question> questions = questionRepository.findAllById(questionIds);
        int totalScore = questions.stream().mapToInt(q -> q.getScore() == null ? 0 : q.getScore()).sum();

        Paper paper = new Paper();
        paper.setCourseId(courseId);
        paper.setTitle(examName + "-试卷");
        paper.setTotalScore(totalScore);
        paper.setQuestionIds(questionIds.stream().map(String::valueOf).collect(Collectors.joining(",")));
        paperRepository.save(paper);

        Exam exam = new Exam();
        exam.setCourseId(courseId);
        exam.setPaperId(paper.getId());
        exam.setExamName(examName);
        exam.setStartTime(start);
        exam.setEndTime(end);
        exam.setClassName(className);
        exam.setExamCode(UUID.randomUUID().toString().substring(0, 6).toUpperCase());
        exam.setStatus("NOT_STARTED");
        exam.setBuilding(blankToDefault(building, "功德楼"));
        exam.setFloor(blankToDefault(floor, "第二层"));
        exam.setRoom(blankToDefault(room, "205班"));

        Exam saved = examRepository.save(exam);
        assignSeats(saved.getId(), saved.getBuilding(), saved.getFloor(), saved.getRoom());
        return saved;
    }

    public Exam createRandomExam(Long courseId, String examName, LocalDateTime start, LocalDateTime end,
                                 String className, int single, int multi, int essay) {
        return createRandomExam(courseId, examName, start, end, className, single, multi, essay,
                "功德楼", "第二层", "205班");
    }

    @Transactional
    public Exam createRandomExam(Long courseId, String examName, LocalDateTime start, LocalDateTime end,
                                 String className, int single, int multi, int essay,
                                 String building, String floor, String room) {
        List<Long> selectedIds = new ArrayList<>();
        questionRepository.findRandomQuestions(courseId, "SINGLE", single).forEach(q -> selectedIds.add(q.getId()));
        questionRepository.findRandomQuestions(courseId, "MULTIPLE", multi).forEach(q -> selectedIds.add(q.getId()));
        questionRepository.findRandomQuestions(courseId, "ESSAY", essay).forEach(q -> selectedIds.add(q.getId()));
        if (selectedIds.isEmpty()) {
            throw new RuntimeException("题库中符合条件的题目不足，无法组卷");
        }
        return createAndPublishExam(courseId, examName, start, end, className, selectedIds,
                building, floor, room);
    }

    @Transactional
    public int assignSeats(Long examId, String building, String floor, String room) {
        Exam exam = examRepository.findById(examId).orElseThrow(() -> new RuntimeException("考试不存在"));
        if (building != null && !building.trim().isEmpty()) exam.setBuilding(building.trim());
        if (floor != null && !floor.trim().isEmpty()) exam.setFloor(floor.trim());
        if (room != null && !room.trim().isEmpty()) exam.setRoom(room.trim());
        if (exam.getBuilding() == null || exam.getBuilding().isBlank()) exam.setBuilding("功德楼");
        if (exam.getFloor() == null || exam.getFloor().isBlank()) exam.setFloor("第二层");
        if (exam.getRoom() == null || exam.getRoom().isBlank()) exam.setRoom("205班");
        examRepository.save(exam);

        List<User> students = userRepository.findAll().stream()
                .filter(u -> "STUDENT".equalsIgnoreCase(u.getRole()))
                .filter(u -> exam.getClassName() == null || exam.getClassName().isBlank()
                        || exam.getClassName().equals(u.getClassName()))
                .sorted(Comparator.comparing(User::getId))
                .collect(Collectors.toList());

        examSeatRepository.deleteByExamId(examId);
        examSeatRepository.flush();
        if (students.isEmpty()) return 0;

        int n = students.size();
        List<Integer> seatPool = new ArrayList<>();
        List<Integer> ticketSeqPool = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            seatPool.add(i);
            ticketSeqPool.add(i);
        }
        Collections.shuffle(seatPool, new Random());
        Collections.shuffle(ticketSeqPool, new Random());

        String b = exam.getBuilding();
        String f = exam.getFloor();
        String r = exam.getRoom();

        List<ExamSeat> seats = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            User stu = students.get(i);
            int seatNo = seatPool.get(i);
            int ticketSeq = ticketSeqPool.get(i);

            ExamSeat seat = new ExamSeat();
            seat.setExamId(examId);
            seat.setStudentId(stu.getId());
            seat.setSeatNo(seatNo);
            seat.setTicketNo(String.format("K%04d%04d", examId, ticketSeq));
            seat.setBuilding(b);
            seat.setFloor(f);
            seat.setRoom(r);
            seat.setFullLocation(b + f + r + seatNo + "号");
            seat.setCreateTime(LocalDateTime.now());
            seats.add(seat);
        }
        examSeatRepository.saveAll(seats);
        return n;
    }

    private void assignMissingSeats(Long examId, Exam exam) {
        List<User> students = userRepository.findAll().stream()
                .filter(u -> "STUDENT".equalsIgnoreCase(u.getRole()))
                .filter(u -> exam.getClassName() == null || exam.getClassName().isBlank()
                        || exam.getClassName().equals(u.getClassName()))
                .sorted(Comparator.comparing(User::getId))
                .collect(Collectors.toList());
        if (students.isEmpty()) return;

        List<ExamSeat> existing = examSeatRepository.findByExamId(examId);
        Set<Long> assignedIds = existing.stream().map(ExamSeat::getStudentId).collect(Collectors.toSet());
        List<User> missing = students.stream()
                .filter(u -> !assignedIds.contains(u.getId()))
                .collect(Collectors.toList());
        if (missing.isEmpty()) return;

        Set<Integer> usedSeats = existing.stream().map(ExamSeat::getSeatNo).collect(Collectors.toSet());
        Set<String> usedTickets = existing.stream().map(ExamSeat::getTicketNo).collect(Collectors.toSet());

        List<Integer> freeSeats = new ArrayList<>();
        for (int i = 1; i <= students.size(); i++) {
            if (!usedSeats.contains(i)) freeSeats.add(i);
        }
        Collections.shuffle(freeSeats, new Random());

        String b = blankToDefault(exam.getBuilding(), "功德楼");
        String f = blankToDefault(exam.getFloor(), "第二层");
        String r = blankToDefault(exam.getRoom(), "205班");
        Random random = new Random();

        List<ExamSeat> toSave = new ArrayList<>();
        for (User stu : missing) {
            int seatNo;
            if (!freeSeats.isEmpty()) {
                seatNo = freeSeats.remove(freeSeats.size() - 1);
            } else {
                seatNo = students.size() + 1;
                while (usedSeats.contains(seatNo)) seatNo++;
            }
            usedSeats.add(seatNo);

            String ticketNo;
            do {
                ticketNo = String.format("K%04d%04d", examId, random.nextInt(9000) + 1000);
            } while (usedTickets.contains(ticketNo));
            usedTickets.add(ticketNo);

            ExamSeat seat = new ExamSeat();
            seat.setExamId(examId);
            seat.setStudentId(stu.getId());
            seat.setSeatNo(seatNo);
            seat.setTicketNo(ticketNo);
            seat.setBuilding(b);
            seat.setFloor(f);
            seat.setRoom(r);
            seat.setFullLocation(b + f + r + seatNo + "号");
            seat.setCreateTime(LocalDateTime.now());
            toSave.add(seat);
        }
        examSeatRepository.saveAll(toSave);
    }

    @Transactional
    public Map<String, Object> getAdmissionTicket(Long examId, Long studentId) {
        Exam exam = examRepository.findById(examId).orElseThrow(() -> new RuntimeException("考试不存在"));
        User stu = userRepository.findById(studentId).orElseThrow(() -> new RuntimeException("学生不存在"));

        ExamSeat seat = examSeatRepository.findByExamIdAndStudentId(examId, studentId).orElse(null);
        if (seat == null) {
            assignMissingSeats(examId, exam);
            seat = examSeatRepository.findByExamIdAndStudentId(examId, studentId).orElse(null);
        }
        if (seat == null) {
            throw new RuntimeException("暂无该考生的座位分配信息，请确认学生班级是否与考试班级一致");
        }

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("examId", exam.getId());
        map.put("examName", exam.getExamName());
        map.put("examCode", exam.getExamCode());
        map.put("startTime", exam.getStartTime());
        map.put("endTime", exam.getEndTime());
        map.put("className", exam.getClassName());
        map.put("studentId", stu.getId());
        map.put("username", stu.getUsername());
        map.put("realName", stu.getRealName());
        map.put("studentClassName", stu.getClassName());
        map.put("ticketNo", seat.getTicketNo());
        map.put("seatNo", seat.getSeatNo());
        map.put("building", seat.getBuilding());
        map.put("floor", seat.getFloor());
        map.put("room", seat.getRoom());
        map.put("fullLocation", seat.getFullLocation());
        return map;
    }

    private String blankToDefault(String v, String def) {
        return (v == null || v.trim().isEmpty()) ? def : v.trim();
    }

    @Transactional
    public void checkExamAccess(Long examId, Long studentId) {
        synchronized (lockForStudent(studentId)) {
            Exam exam = examRepository.findById(examId).orElseThrow(() -> new RuntimeException("考试不存在"));
            LocalDateTime now = LocalDateTime.now();
            if (now.isBefore(exam.getStartTime())) throw new RuntimeException("考试未开始");
            if (now.isAfter(exam.getEndTime())) throw new RuntimeException("考试已结束");
            if ("CANCELED".equals(exam.getStatus())) throw new RuntimeException("考试已被教师撤销");

            ScoreRecord sr = scoreRecordRepository.findByExamIdAndStudentId(examId, studentId).orElse(null);
            if (sr != null && Boolean.TRUE.equals(sr.getSubmitted())) {
                throw new RuntimeException("您已交卷或考试已终止，不能再次进入考试");
            }

            ExamSession session = examSessionRepository.findByStudentId(studentId).orElse(null);
            if (session != null && session.getExpireTime() != null && session.getExpireTime().isBefore(now)) {
                examSessionRepository.delete(session);
                session = null;
            }

            if (session != null) {
                doTerminate(session.getExamId(), studentId, "考试中断或重复进入，系统已终止本次考试");
                throw new RuntimeException("检测到考试中断或重复进入，本次考试已终止，不能再次考试");
            }

            ExamSession s = new ExamSession();
            s.setStudentId(studentId);
            s.setExamId(examId);
            s.setLastActiveTime(now);
            s.setExpireTime(exam.getEndTime());
            try {
                examSessionRepository.saveAndFlush(s);
            } catch (DataIntegrityViolationException e) {
                throw new RuntimeException("检测到考试中断或重复进入，本次考试已终止，不能再次考试");
            }
        }
    }

    @Transactional
    public void terminateExamByInterrupt(Long examId, Long studentId, String reason) {
        doTerminate(examId, studentId, reason == null || reason.isBlank() ? "考试中断/违规终止" : reason);
    }

    private void doTerminate(Long examId, Long studentId, String reason) {
        if (examId == null || studentId == null) return;
        synchronized (lockForStudent(studentId)) {
            ScoreRecord existing = scoreRecordRepository.findByExamIdAndStudentId(examId, studentId).orElse(null);
            if (existing != null && Boolean.TRUE.equals(existing.getSubmitted())) {
                examSessionRepository.findByStudentId(studentId).ifPresent(s -> {
                    if (s.getExamId().equals(examId)) examSessionRepository.delete(s);
                });
                return;
            }

            List<AnswerRecord> records = answerRecordRepository.findByExamIdAndStudentId(examId, studentId);
            Map<Long, Question> qMap = loadQuestionMap(examId);
            int objectiveScore = 0;
            for (AnswerRecord r : records) {
                Question q = qMap.get(r.getQuestionId());
                if (q == null) continue;
                if (isObjective(q)) {
                    if (isCorrect(q, r.getStudentAnswer())) {
                        int sc = q.getScore() == null ? 0 : q.getScore();
                        r.setScore(sc);
                        objectiveScore += sc;
                    } else {
                        r.setScore(0);
                    }
                    answerRecordRepository.save(r);
                }
            }

            ScoreRecord scoreRecord = existing != null ? existing : new ScoreRecord();
            scoreRecord.setExamId(examId);
            scoreRecord.setStudentId(studentId);
            if (scoreRecord.getSubjectiveScore() == null) scoreRecord.setSubjectiveScore(0);
            if (scoreRecord.getIsPublished() == null) scoreRecord.setIsPublished(false);
            scoreRecord.setObjectiveScore(objectiveScore);
            scoreRecord.setTotalScore(objectiveScore + scoreRecord.getSubjectiveScore());
            scoreRecord.setSubmitted(true);
            scoreRecord.setAdjustReason(reason);
            scoreRecordRepository.save(scoreRecord);

            examSessionRepository.findByStudentId(studentId).ifPresent(s -> {
                if (s.getExamId().equals(examId)) examSessionRepository.delete(s);
            });
        }
    }

    @Transactional
    public void releaseSession(Long studentId, Long examId) {
        examSessionRepository.findByStudentId(studentId).ifPresent(s -> {
            if (examId == null || s.getExamId().equals(examId)) {
                examSessionRepository.delete(s);
            }
        });
    }

    public List<AnswerRecord> getMyAnswers(Long examId, Long studentId) {
        return answerRecordRepository.findByExamIdAndStudentId(examId, studentId);
    }

    @Transactional
    public void saveAnswer(Long examId, Long studentId, Long questionId, String answer) {
        synchronized (lockForStudent(studentId)) {
            touchSession(examId, studentId);
            upsertAnswer(examId, studentId, questionId, answer != null ? answer : "");
        }
    }

    @Transactional
    public void saveAnswers(Long examId, Long studentId, List<Map<String, Object>> answers) {
        if (answers == null || answers.isEmpty()) return;
        synchronized (lockForStudent(studentId)) {
            touchSession(examId, studentId);

            List<Long> questionIds = new ArrayList<>();
            Map<Long, String> answerMap = new LinkedHashMap<>();
            for (Map<String, Object> a : answers) {
                Long qid = toLong(a.get("questionId"));
                if (qid == null) continue;
                answerMap.put(qid, a.get("answer") == null ? "" : String.valueOf(a.get("answer")));
                questionIds.add(qid);
            }
            if (questionIds.isEmpty()) return;

            // 一次查询取回已有记录，再更新或新建，最后批量落库
            Map<Long, AnswerRecord> existingMap = answerRecordRepository
                    .findByExamIdAndStudentIdAndQuestionIdIn(examId, studentId, questionIds).stream()
                    .collect(Collectors.toMap(AnswerRecord::getQuestionId, r -> r, (a, b) -> a));

            List<AnswerRecord> toSave = new ArrayList<>();
            for (Map.Entry<Long, String> en : answerMap.entrySet()) {
                AnswerRecord rec = existingMap.get(en.getKey());
                if (rec == null) {
                    rec = new AnswerRecord();
                    rec.setExamId(examId);
                    rec.setStudentId(studentId);
                    rec.setQuestionId(en.getKey());
                    rec.setScore(0);
                }
                rec.setStudentAnswer(en.getValue());
                toSave.add(rec);
            }
            answerRecordRepository.saveAll(toSave);
        }
    }

    private void touchSession(Long examId, Long studentId) {
        examSessionRepository.findByStudentId(studentId).ifPresent(s -> {
            if (s.getExamId().equals(examId)) {
                s.setLastActiveTime(LocalDateTime.now());
                examSessionRepository.save(s);
            }
        });
    }

    private void upsertAnswer(Long examId, Long studentId, Long questionId, String answer) {
        AnswerRecord record = answerRecordRepository
                .findByExamIdAndStudentIdAndQuestionId(examId, studentId, questionId)
                .orElseGet(() -> {
                    AnswerRecord r = new AnswerRecord();
                    r.setExamId(examId);
                    r.setStudentId(studentId);
                    r.setQuestionId(questionId);
                    r.setScore(0);
                    return r;
                });
        record.setStudentAnswer(answer);
        answerRecordRepository.save(record);
    }

    public ScoreRecord submitExam(Long examId, Long studentId) {
        return submitExam(examId, studentId, false);
    }

    @Transactional
    public ScoreRecord submitExam(Long examId, Long studentId, boolean force) {
        synchronized (lockForStudent(studentId)) {
            ScoreRecord existing = scoreRecordRepository.findByExamIdAndStudentId(examId, studentId).orElse(null);
            if (existing != null && Boolean.TRUE.equals(existing.getSubmitted())) {
                throw new RuntimeException("您已提交过该场考试，不能再次交卷或考试");
            }

            if (!force) {
                validateAllAnswered(examId, studentId);
            }

            List<AnswerRecord> records = answerRecordRepository.findByExamIdAndStudentId(examId, studentId);
            Map<Long, Question> qMap = loadQuestionMap(examId);
            int objectiveScore = 0;
            for (AnswerRecord r : records) {
                Question q = qMap.get(r.getQuestionId());
                if (q == null) continue;
                if (isObjective(q)) {
                    if (isCorrect(q, r.getStudentAnswer())) {
                        int sc = q.getScore() == null ? 0 : q.getScore();
                        r.setScore(sc);
                        objectiveScore += sc;
                    } else {
                        r.setScore(0);
                    }
                    answerRecordRepository.save(r);
                }
            }

            ScoreRecord scoreRecord = existing != null ? existing : new ScoreRecord();
            scoreRecord.setExamId(examId);
            scoreRecord.setStudentId(studentId);
            if (scoreRecord.getSubjectiveScore() == null) scoreRecord.setSubjectiveScore(0);
            if (scoreRecord.getIsPublished() == null) scoreRecord.setIsPublished(false);
            scoreRecord.setObjectiveScore(objectiveScore);
            scoreRecord.setTotalScore(objectiveScore + scoreRecord.getSubjectiveScore());
            scoreRecord.setSubmitted(true);

            examSessionRepository.deleteByStudentId(studentId);
            try {
                return scoreRecordRepository.saveAndFlush(scoreRecord);
            } catch (DataIntegrityViolationException e) {
                throw new RuntimeException("您已提交过该场考试，不能再次交卷或考试");
            }
        }
    }

    private void validateAllAnswered(Long examId, Long studentId) {
        List<Question> questions = getExamQuestions(examId);
        if (questions == null || questions.isEmpty()) return;

        List<AnswerRecord> records = answerRecordRepository.findByExamIdAndStudentId(examId, studentId);
        Map<Long, String> answerMap = new HashMap<>();
        for (AnswerRecord r : records) {
            answerMap.put(r.getQuestionId(), r.getStudentAnswer());
        }

        int missing = 0;
        for (Question q : questions) {
            String ans = answerMap.get(q.getId());
            if (ans == null || ans.trim().isEmpty()) {
                missing++;
            }
        }
        if (missing > 0) {
            throw new RuntimeException("还有 " + missing + " 道题未作答，请全部作答后再交卷！");
        }
    }

    private boolean isCorrect(Question q, String studentAnswer) {
        if (studentAnswer == null || q.getAnswer() == null) return false;
        String std = q.getAnswer().trim();
        String stu = studentAnswer.trim();
        if ("MULTIPLE".equals(q.getType())) {
            Set<String> stdSet = splitAnswer(std);
            Set<String> stuSet = splitAnswer(stu);
            return !stdSet.isEmpty() && stdSet.equals(stuSet);
        }
        return std.equalsIgnoreCase(stu);
    }

    private Set<String> splitAnswer(String ans) {
        Set<String> set = new HashSet<>();
        for (String part : ans.split("[,，;；\\s]+")) {
            part = part.trim().toUpperCase();
            if (part.isEmpty()) continue;
            if (part.length() > 1 && part.chars().allMatch(Character::isLetter)) {
                for (char c : part.toCharArray()) set.add(String.valueOf(c));
            } else {
                set.add(part);
            }
        }
        return set;
    }

    @Transactional
    public void gradeSubjective(Long examId, Long studentId, Long questionId, int score) {
        synchronized (lockForStudent(studentId)) {
            Question q = questionRepository.findById(questionId)
                    .orElseThrow(() -> new RuntimeException("题目不存在"));
            if (isObjective(q)) {
                throw new RuntimeException("该题为客观题，系统已自动判分，不允许人工修改分数！");
            }
            if (score < 0 || (q.getScore() != null && score > q.getScore())) {
                throw new RuntimeException("分数不合法，应在 0 ~ " + q.getScore() + " 之间");
            }
            AnswerRecord record = answerRecordRepository
                    .findByExamIdAndStudentIdAndQuestionId(examId, studentId, questionId)
                    .orElseThrow(() -> new RuntimeException("答题记录不存在"));
            record.setScore(score);
            answerRecordRepository.save(record);
            recalculateScore(examId, studentId, null);
        }
    }

    @Transactional
    public void adjustScore(Long examId, Long studentId, Integer newTotalScore, String reason) {
        synchronized (lockForStudent(studentId)) {
            if (newTotalScore == null || newTotalScore < 0) {
                throw new RuntimeException("总分不合法");
            }
            if (reason == null || reason.trim().isEmpty()) {
                throw new RuntimeException("调整原因不能为空");
            }
            recalculateScore(examId, studentId, newTotalScore);
            ScoreRecord record = scoreRecordRepository.findByExamIdAndStudentId(examId, studentId)
                    .orElseThrow(() -> new RuntimeException("成绩记录不存在"));
            record.setAdjustReason(reason);
            scoreRecordRepository.save(record);
        }
    }

    private void recalculateScore(Long examId, Long studentId, Integer forceTotal) {
        synchronized (lockForStudent(studentId)) {
            List<AnswerRecord> records = answerRecordRepository.findByExamIdAndStudentId(examId, studentId);
            Map<Long, Question> qMap = loadQuestionMap(examId);
            int totalSub = 0, totalObj = 0;
            for (AnswerRecord ar : records) {
                Question q = qMap.get(ar.getQuestionId());
                if (q != null) {
                    int sc = ar.getScore() == null ? 0 : ar.getScore();
                    if (isSubjective(q)) totalSub += sc;
                    else totalObj += sc;
                }
            }
            ScoreRecord s = scoreRecordRepository.findByExamIdAndStudentId(examId, studentId)
                    .orElseThrow(() -> new RuntimeException("成绩记录不存在"));
            s.setSubjectiveScore(totalSub);
            s.setObjectiveScore(totalObj);
            s.setTotalScore(forceTotal != null ? forceTotal : (totalObj + totalSub));
            scoreRecordRepository.save(s);
        }
    }

    @Transactional
    public void publishScores(Long examId) {
        List<ScoreRecord> records = scoreRecordRepository.findByExamId(examId);
        records.forEach(s -> s.setIsPublished(true));
        scoreRecordRepository.saveAll(records);
    }

    // ======= 统计与报表（补充 AI 分析所需的标签、难度、考试名、班级名） =======
    public Map<String, Object> getExamStatistics(Long examId) {
        Exam examObj = examRepository.findById(examId).orElse(null);
        List<ScoreRecord> allScores = scoreRecordRepository.findByExamId(examId);
        List<ScoreRecord> scores = allScores.stream()
                .filter(s -> Boolean.TRUE.equals(s.getSubmitted()))
                .collect(Collectors.toList());
        if (scores.isEmpty() && !allScores.isEmpty()) {
            scores = allScores;
        }

        Map<String, Object> map = new LinkedHashMap<>();
        if (examObj != null) {
            map.put("examName", examObj.getExamName());
            map.put("className", examObj.getClassName());
        }
        if (scores.isEmpty()) {
            map.put("count", 0);
            map.put("questionStats", Collections.emptyList());
            return map;
        }

        int max = Integer.MIN_VALUE, min = Integer.MAX_VALUE, pass = 0;
        double sum = 0;
        int[] seg = new int[5];

        for (ScoreRecord s : scores) {
            int sc = s.getTotalScore() == null ? 0 : s.getTotalScore();
            sum += sc;
            if (sc > max) max = sc;
            if (sc < min) min = sc;
            if (sc >= 60) pass++;
            if (sc < 60) seg[0]++;
            else if (sc < 70) seg[1]++;
            else if (sc < 80) seg[2]++;
            else if (sc < 90) seg[3]++;
            else seg[4]++;
        }
        map.put("count", scores.size());
        map.put("avg", sum / scores.size());
        map.put("max", max);
        map.put("min", min);
        map.put("passRate", String.format("%.1f%%", pass * 100.0 / scores.size()));
        map.put("segments", seg);

        List<Question> questions = getExamQuestions(examId);
        int totalPossibleScore = questions.stream().mapToInt(q -> q.getScore() == null ? 0 : q.getScore()).sum();
        map.put("totalPossibleScore", totalPossibleScore);

        Set<Long> studentIds = scores.stream().map(ScoreRecord::getStudentId).collect(Collectors.toSet());
        Map<Long, User> userMap = userRepository.findAllById(studentIds).stream()
                .collect(Collectors.toMap(User::getId, u -> u));

        // 一次性取出本场全部答题记录，再按学生分组，避免对每个学生逐条查询
        Map<Long, Map<Long, AnswerRecord>> studentAnswerMap = new HashMap<>();
        for (AnswerRecord r : answerRecordRepository.findByExamId(examId)) {
            studentAnswerMap.computeIfAbsent(r.getStudentId(), k -> new HashMap<>())
                    .put(r.getQuestionId(), r);
        }

        List<Map<String, Object>> questionStats = new ArrayList<>();
        int qIndex = 1;
        for (Question q : questions) {
            Map<String, Object> qs = new LinkedHashMap<>();
            qs.put("index", qIndex++);
            qs.put("questionId", q.getId());
            qs.put("type", q.getType());
            qs.put("content", q.getContent());
            qs.put("standardAnswer", q.getAnswer());
            qs.put("tags", q.getTags());
            qs.put("difficulty", q.getDifficulty());
            int maxScore = q.getScore() == null ? 0 : q.getScore();
            qs.put("maxScore", maxScore);

            boolean isObjective = List.of("SINGLE", "MULTIPLE", "JUDGE").contains(q.getType());
            qs.put("objective", isObjective);

            if (isObjective) {
                int correctCount = 0;
                int answeredCount = 0;
                for (ScoreRecord s : scores) {
                    AnswerRecord ar = studentAnswerMap
                            .getOrDefault(s.getStudentId(), Collections.emptyMap())
                            .get(q.getId());
                    if (ar != null && ar.getStudentAnswer() != null && !ar.getStudentAnswer().trim().isEmpty()) {
                        answeredCount++;
                        if (isCorrect(q, ar.getStudentAnswer())) {
                            correctCount++;
                        }
                    }
                }
                double rate = correctCount * 100.0 / scores.size();
                qs.put("answeredCount", answeredCount);
                qs.put("correctCount", correctCount);
                qs.put("correctRate", String.format("%.1f%%", rate));
                qs.put("correctRateValue", Math.round(rate * 10.0) / 10.0);
            } else {
                int answeredCount = 0;
                int gradedCount = 0;
                int totalScoreObtained = 0;
                int maxObtained = Integer.MIN_VALUE;
                int minObtained = Integer.MAX_VALUE;
                List<Map<String, Object>> scoreDetails = new ArrayList<>();

                for (ScoreRecord s : scores) {
                    AnswerRecord ar = studentAnswerMap
                            .getOrDefault(s.getStudentId(), Collections.emptyMap())
                            .get(q.getId());
                    int sc = (ar != null && ar.getScore() != null) ? ar.getScore() : 0;
                    if (ar != null && ar.getStudentAnswer() != null && !ar.getStudentAnswer().trim().isEmpty()) {
                        answeredCount++;
                    }
                    gradedCount++;
                    totalScoreObtained += sc;
                    if (sc > maxObtained) maxObtained = sc;
                    if (sc < minObtained) minObtained = sc;

                    User stu = userMap.get(s.getStudentId());
                    Map<String, Object> detail = new LinkedHashMap<>();
                    detail.put("studentId", s.getStudentId());
                    detail.put("studentName", stu != null ? stu.getRealName() : ("学生" + s.getStudentId()));
                    detail.put("username", stu != null ? stu.getUsername() : "");
                    detail.put("score", sc);
                    detail.put("studentAnswer", ar != null ? ar.getStudentAnswer() : "");
                    scoreDetails.add(detail);
                }
                if (gradedCount == 0) {
                    maxObtained = 0;
                    minObtained = 0;
                }
                double avgScore = gradedCount == 0 ? 0 : (double) totalScoreObtained / gradedCount;
                double scoreRate = maxScore == 0 ? 0 : avgScore * 100.0 / maxScore;

                qs.put("answeredCount", answeredCount);
                qs.put("gradedCount", gradedCount);
                qs.put("avgScore", Math.round(avgScore * 100.0) / 100.0);
                qs.put("maxObtained", maxObtained);
                qs.put("minObtained", minObtained);
                qs.put("scoreRate", String.format("%.1f%%", scoreRate));
                qs.put("scoreRateValue", Math.round(scoreRate * 10.0) / 10.0);
                qs.put("scoreDetails", scoreDetails);
            }
            questionStats.add(qs);
        }
        map.put("questionStats", questionStats);
        return map;
    }

    public void exportScoresToExcel(Long examId, HttpServletResponse response) throws IOException {
        List<ScoreRecord> records = scoreRecordRepository.findByExamId(examId);
        List<ScoreExportDTO> exportData = new ArrayList<>();
        for (ScoreRecord record : records) {
            User student = userRepository.findById(record.getStudentId()).orElse(null);
            if (student != null) {
                ScoreExportDTO dto = new ScoreExportDTO();
                dto.setUsername(student.getUsername());
                dto.setRealName(student.getRealName());
                dto.setObjectiveScore(record.getObjectiveScore());
                dto.setSubjectiveScore(record.getSubjectiveScore());
                dto.setTotalScore(record.getTotalScore());
                exportData.add(dto);
            }
        }
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setCharacterEncoding("utf-8");
        String fileName = URLEncoder.encode("考试成绩表", StandardCharsets.UTF_8).replaceAll("\\+", "%20");
        response.setHeader("Content-disposition", "attachment;filename*=utf-8''" + fileName + ".xlsx");
        EasyExcel.write(response.getOutputStream(), ScoreExportDTO.class).sheet("成绩单").doWrite(exportData);
    }
}