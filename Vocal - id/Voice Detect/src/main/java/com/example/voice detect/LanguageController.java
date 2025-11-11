package com.example.voicedetect;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.optimaize.langdetect.LanguageDetector;
import com.optimaize.langdetect.LanguageDetectorBuilder;
import com.optimaize.langdetect.ngram.NgramExtractors;
import com.optimaize.langdetect.profiles.LanguageProfile;
import com.optimaize.langdetect.profiles.LanguageProfileReader;
import com.optimaize.langdetect.text.CommonTextObjectFactories;
import com.optimaize.langdetect.text.TextObject;
import com.optimaize.langdetect.text.TextObjectFactory;
import org.apache.commons.io.FileUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import jakarta.annotation.PostConstruct;
import java.io.*;
import java.nio.file.Files;
import java.util.*;

@RestController
@RequestMapping("/api")
public class LanguageController {

    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024; // 10MB
    private static final Set<String> ALLOWED_EXTENSIONS = Set.of("wav", "mp3", "ogg", "m4a", "flac");
    private static final Set<String> ALLOWED_LANGUAGES = Set.of("en", "de", "es");
    private static final double MIN_CONFIDENCE = 0.7;
    
    private LanguageDetector languageDetector;
    private TextObjectFactory textObjectFactory;
    private ObjectMapper objectMapper;
    
    private final Map<String, String> languageNames = Map.of(
        "en", "English",
        "de", "German",
        "es", "Spanish",
        "unknown", "Unknown"
    );

    @PostConstruct
    public void init() throws IOException {
        // Initialize language detector with only en, de, es
        List<LanguageProfile> languageProfiles = new LanguageProfileReader().read(
            Arrays.asList("en", "de", "es")
        );
        
        languageDetector = LanguageDetectorBuilder.create(NgramExtractors.standard())
                .withProfiles(languageProfiles)
                .build();
        
        textObjectFactory = CommonTextObjectFactories.forDetectingOnLargeText();
        objectMapper = new ObjectMapper();
        
        System.out.println("✅ Language detector initialized with: English, German, Spanish");
    }

    @PostMapping("/detect")
    public ResponseEntity<?> detectLanguage(@RequestParam("audio") MultipartFile audioFile) {
        File tempAudioFile = null;
        File tempWavFile = null;
        
        try {
            // Validation
            if (audioFile.isEmpty()) {
                return errorResponse("Audio file is empty", HttpStatus.BAD_REQUEST);
            }
            
            if (audioFile.getSize() > MAX_FILE_SIZE) {
                return errorResponse("File size exceeds 10MB limit", HttpStatus.BAD_REQUEST);
            }
            
            String originalFilename = audioFile.getOriginalFilename();
            if (originalFilename == null || !isValidAudioFile(originalFilename)) {
                return errorResponse("Invalid audio file format. Allowed: " + ALLOWED_EXTENSIONS, 
                                   HttpStatus.BAD_REQUEST);
            }
            
            // Save uploaded file to temp directory
            String extension = getFileExtension(originalFilename);
            tempAudioFile = Files.createTempFile("audio_", "." + extension).toFile();
            audioFile.transferTo(tempAudioFile);
            
            System.out.println("📁 Saved temp file: " + tempAudioFile.getAbsolutePath());
            
            // Convert to WAV if needed
            File audioForTranscription;
            if (!"wav".equalsIgnoreCase(extension)) {
                tempWavFile = Files.createTempFile("audio_converted_", ".wav").toFile();
                convertToWav(tempAudioFile, tempWavFile);
                audioForTranscription = tempWavFile;
                System.out.println("🔄 Converted to WAV: " + tempWavFile.getAbsolutePath());
            } else {
                audioForTranscription = tempAudioFile;
            }
            
            // Transcribe using Python script
            String transcribedText = transcribeAudio(audioForTranscription);
            System.out.println("📝 Transcribed: " + transcribedText);
            
            // Handle empty transcription
            if (transcribedText == null || transcribedText.trim().isEmpty()) {
                return successResponse("unknown", "Unknown", 0.0, "");
            }
            
            // Detect language
            LanguageResult result = detectLanguageFromText(transcribedText);
            
            return successResponse(
                result.language, 
                result.languageName, 
                result.confidence, 
                transcribedText
            );
            
        } catch (Exception e) {
            e.printStackTrace();
            return errorResponse("Internal server error: " + e.getMessage(), 
                               HttpStatus.INTERNAL_SERVER_ERROR);
        } finally {
            // Cleanup temp files
            cleanupFile(tempAudioFile);
            cleanupFile(tempWavFile);
        }
    }

    private void convertToWav(File inputFile, File outputFile) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(
            "ffmpeg", "-i", inputFile.getAbsolutePath(),
            "-ar", "16000",  // 16kHz sample rate
            "-ac", "1",      // mono
            "-y",            // overwrite
            outputFile.getAbsolutePath()
        );
        
        pb.redirectErrorStream(true);
        Process process = pb.start();
        
        // Consume output to prevent blocking
        BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()));
        String line;
        while ((line = reader.readLine()) != null) {
            // Silent consumption, can log if needed
        }
        
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new IOException("FFmpeg conversion failed with exit code: " + exitCode);
        }
    }

   private String transcribeAudio(File wavFile) throws IOException, InterruptedException {
    String pythonCmd = findPythonCommand();
    String scriptPath = new File("transcribe.py").getAbsolutePath();

    System.out.println("=== TRANSCRIPTION DEBUG ===");
    System.out.println("Python: " + pythonCmd);
    System.out.println("Script: " + scriptPath);
    System.out.println("Audio:  " + wavFile.getAbsolutePath());
    System.out.println("==========================");

    ProcessBuilder pb = new ProcessBuilder(pythonCmd, scriptPath, wavFile.getAbsolutePath());
    pb.redirectErrorStream(false); // Keep stdout/stderr separate

    Process process = pb.start();

    // Capture STDOUT
    StringBuilder stdout = new StringBuilder();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
        String line;
        while ((line = reader.readLine()) != null) {
            stdout.append(line).append("\n");
            System.out.println("[PYTHON OUT] " + line);
        }
    }

    // Capture STDERR
    StringBuilder stderr = new StringBuilder();
    try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
        String line;
        while ((line = reader.readLine()) != null) {
            stderr.append(line).append("\n");
            System.err.println("[PYTHON ERR] " + line);
        }
    }

    int exitCode = process.waitFor();
    System.out.println("Python exit code: " + exitCode);

    if (exitCode != 0) {
        throw new IOException("Transcription failed. STDERR:\n" + stderr.toString());
    }

    try {
        JsonNode json = objectMapper.readTree(stdout.toString());
        return json.get("text").asText("");
    } catch (Exception e) {
        throw new IOException("Invalid JSON from Python: " + stdout.toString(), e);
    }
}
    private String findPythonCommand() {
    // Your specific Python path
    String pythonPath = "C:\\Users\\Suriyaa.S\\anaconda3\\python.exe";
    
    // Check if the path exists
    File pythonFile = new File(pythonPath);
    if (pythonFile.exists()) {
        return pythonPath;
    }
    
    // Fallback to trying python3 and python
    for (String cmd : Arrays.asList("python3", "python")) {
        try {
            Process p = new ProcessBuilder(cmd, "--version").start();
            p.waitFor();
            if (p.exitValue() == 0) {
                return cmd;
            }
        } catch (Exception e) {
            // Continue to next
        }
    }
    return "python"; // Default fallback
}

    private LanguageResult detectLanguageFromText(String text) {
        try {
            TextObject textObject = textObjectFactory.forText(text);
            com.google.common.base.Optional<com.optimaize.langdetect.i18n.LdLocale> detectedLang = 
                languageDetector.detect(textObject);
            
            if (!detectedLang.isPresent()) {
                return new LanguageResult("unknown", "Unknown", 0.0);
            }
            
            String langCode = detectedLang.get().getLanguage();
            
            // Get confidence score
            List<com.optimaize.langdetect.DetectedLanguage> probabilities = 
                languageDetector.getProbabilities(textObject);
            
            double confidence = 0.0;
            if (!probabilities.isEmpty()) {
                confidence = probabilities.get(0).getProbability();
            }
            
            // Check if language is in whitelist and confidence is sufficient
            if (!ALLOWED_LANGUAGES.contains(langCode) || confidence < MIN_CONFIDENCE) {
                return new LanguageResult("unknown", "Unknown", 0.0);
            }
            
            return new LanguageResult(
                langCode, 
                languageNames.getOrDefault(langCode, "Unknown"), 
                confidence
            );
            
        } catch (Exception e) {
            e.printStackTrace();
            return new LanguageResult("unknown", "Unknown", 0.0);
        }
    }

    private boolean isValidAudioFile(String filename) {
        String extension = getFileExtension(filename);
        return ALLOWED_EXTENSIONS.contains(extension.toLowerCase());
    }

    private String getFileExtension(String filename) {
        int lastDot = filename.lastIndexOf('.');
        if (lastDot > 0 && lastDot < filename.length() - 1) {
            return filename.substring(lastDot + 1);
        }
        return "";
    }

    private void cleanupFile(File file) {
        if (file != null && file.exists()) {
            try {
                FileUtils.forceDelete(file);
                System.out.println("🗑️  Deleted temp file: " + file.getName());
            } catch (IOException e) {
                System.err.println("⚠️  Failed to delete temp file: " + file.getName());
            }
        }
    }

    private ResponseEntity<Map<String, Object>> successResponse(
            String language, String languageName, double confidence, String transcribedText) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("language", language);
        response.put("language_name", languageName);
        response.put("confidence", Math.round(confidence * 100.0) / 100.0);
        response.put("transcribed_text", transcribedText);
        return ResponseEntity.ok(response);
    }

    private ResponseEntity<Map<String, Object>> errorResponse(String message, HttpStatus status) {
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("error", message);
        response.put("status", status.value());
        return ResponseEntity.status(status).body(response);
    }

    // Helper class for language detection results
    private static class LanguageResult {
        String language;
        String languageName;
        double confidence;
        
        LanguageResult(String language, String languageName, double confidence) {
            this.language = language;
            this.languageName = languageName;
            this.confidence = confidence;
        }
    }
}