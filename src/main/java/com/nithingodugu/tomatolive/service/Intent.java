package com.nithingodugu.tomatolive.service;

import java.util.*;

enum Intent {
    TRACK("where is my order, track my food, rider location, where is the driver, order status, " +
            "when will it arrive, delivery eta, when can i expect delivery, has it been picked up, " +
            "is my food ready, show current position, order update, has it been delivered"),
    DELAY("why is it late, why is my order delayed, delay reason, what is taking so long, " +
            "food still waiting, why has it not arrived, stuck, running late, slow delivery, " +
            "why is the rider not moving, taking forever, late order, why the delay");

    private final Map<String, Integer> counts = new HashMap<>();
    private int size;

    Intent(String examples) {
        for (String word : examples.split("[^a-z]+")) {
            counts.merge(word, 1, Integer::sum);
            size++;
        }
    }

    // Multinomial naive Bayes. Only intent is predicted, never the order state.
    static Intent classify(String question) {
        Set<String> words = new HashSet<>(TRACK.counts.keySet());
        words.addAll(DELAY.counts.keySet());
        String[] tokens = question.toLowerCase(Locale.ROOT).split("[^a-z]+");
        if (Arrays.stream(tokens).noneMatch(w -> words.contains(w) && w.length() > 2
                && !Set.of("the", "has", "can", "been", "will", "what").contains(w))) return null;
        return DELAY.score(tokens, words) > TRACK.score(tokens, words) ? DELAY : TRACK;
    }

    private double score(String[] tokens, Set<String> words) {
        double score = 0;
        for (String token : tokens) {
            if (words.contains(token))
                score += Math.log((counts.getOrDefault(token, 0) + 1.0) / (size + words.size()));
        }
        return score;
    }
}
