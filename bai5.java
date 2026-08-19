package com.example.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.stereotype.Service;

@Service
public class SelfHealingExtractionService {

    private static final Logger logger = LoggerFactory.getLogger(SelfHealingExtractionService.class);
    private final ChatClient chatClient;

    // Định nghĩa Record dữ liệu cần trích xuất
    public record ExtractedData(String title, String summary, String category) {}

    public SelfHealingExtractionService(ChatClient.Builder chatClientBuilder) {
        this.chatClient = chatClientBuilder.build();
    }

    /**
     * Trích xuất dữ liệu từ văn bản thô với cơ chế Self-Healing (Retry + Error Feedback Loop)
     * 
     * @param rawText Văn bản đầu vào cần trích xuất
     * @param maxRetries Số lần thử lại tối đa
     * @return ExtractedData đối tượng kết quả hoặc fallback record nếu thất bại
     */
    public ExtractedData extractWithRetry(String rawText, int maxRetries) {
        BeanOutputConverter<ExtractedData> converter = new BeanOutputConverter<>(ExtractedData.class);
        
        String basePrompt = "Hãy trích xuất thông tin từ đoạn văn bản sau và trả về định dạng JSON:\n" 
                + rawText + "\n\n" + converter.getFormat();
        
        StringBuilder currentPrompt = new StringBuilder(basePrompt);

        for (int attempt = 1; attempt <= maxRetries; attempt++) {
            try {
                logger.info("Thực hiện gọi AI trích xuất dữ liệu (Lần thử {}/{})", attempt, maxRetries);
                
                String response = chatClient.prompt()
                        .user(currentPrompt.toString())
                        .call()
                        .content();

                // Chuyển đổi JSON sang Object (Có thể ném ngoại lệ nếu JSON lỗi)
                return converter.convert(response);
            } catch (Exception e) {
                logger.warn("Lần thử {} thất bại do lỗi parse JSON: {}", attempt, e.getMessage());
                
                if (attempt == maxRetries) {
                    logger.error("Đã vượt quá số lần retry tối đa ({}) mà không thể trích xuất thành công.", maxRetries);
                    break;
                }

                // Error Feedback Loop: Tích lũy thông điệp lỗi vào Prompt để AI tự điều chỉnh
                currentPrompt.append("\n\n[LỖI TRƯỚC ĐÓ]: Kết quả trả về không tuân thủ đúng định dạng JSON. Chi tiết lỗi từ Jackson:\n")
                             .append(e.getMessage())
                             .append("\nHãy sửa lại dữ liệu và CHỈ trả về duy nhất chuỗi JSON hợp lệ tuân thủ đúng schema cấu trúc được yêu cầu.");
            }
        }

        // Trả về đối tượng Fallback mặc định khi vượt quá maxRetries
        return getFallbackData();
    }

    private ExtractedData getFallbackData() {
        return new ExtractedData("N/A", "Không thể trích xuất dữ liệu do lỗi định dạng AI kéo dài.", "UNKNOWN");
    }
}