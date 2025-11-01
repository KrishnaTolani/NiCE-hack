package com.nice.avishkar;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.util.*;

public class TravelOptimizerImpl implements ITravelOptimizer {

    private boolean generateSummary;
    
    static class Edge {
        String dest;
        String mode;
        String depTime;
        String arrTime;
        int cost;
        int time;
        
        Edge(String dest, String mode, String depTime, String arrTime, int cost, int time) {
            this.dest = dest;
            this.mode = mode;
            this.depTime = depTime;
            this.arrTime = arrTime;
            this.cost = cost;
            this.time = time;
        }
    }
    
    static class PathResult {
        List<Route> routes;
        int totalTime;
        int totalCost;
        int hops;
        
        PathResult() {
            this.routes = new ArrayList<>();
            this.totalTime = Integer.MAX_VALUE;
            this.totalCost = Integer.MAX_VALUE;
            this.hops = Integer.MAX_VALUE;
        }
    }

    TravelOptimizerImpl(boolean generateSummary) {
        this.generateSummary = generateSummary;
    }

    public Map<String, OptimalTravelSchedule> getOptimalTravelOptions(ResourceInfo resourceInfo) throws IOException {
        Map<String, List<Edge>> graph = parseSchedules(resourceInfo.getTransportSchedulePath());
        List<CustomerRequest> requests = parseCustomerRequests(resourceInfo.getCustomerRequestPath());
        
        Map<String, OptimalTravelSchedule> results = new HashMap<>();
        
        for (CustomerRequest req : requests) {
            PathResult result = findOptimalPath(graph, req.source, req.destination, req.criteria);
            
            String summary = "Not generated";
            if (generateSummary) {
                if (result.routes.isEmpty()) {
                    summary = "No routes available";
                } else {
                    summary = generateTravelSummary(result, req.criteria);
                }
            }
            
            int value = getValueByCriteria(result, req.criteria);
            results.put(req.requestId, new OptimalTravelSchedule(result.routes, req.criteria, value, summary));
        }
        
        return results;
    }
    
    private Map<String, List<Edge>> parseSchedules(java.nio.file.Path schedulePath) throws IOException {
        Map<String, List<Edge>> graph = new HashMap<>();
        
        try (BufferedReader reader = Files.newBufferedReader(schedulePath)) {
            reader.readLine(); // Skip header
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split(",");
                String source = parts[0];
                String dest = parts[1];
                String mode = parts[2];
                String depTime = parts[3];
                String arrTime = parts[4];
                int cost = Integer.parseInt(parts[5]);
                int time = calculateTimeDiff(depTime, arrTime);
                
                graph.computeIfAbsent(source, k -> new ArrayList<>())
                     .add(new Edge(dest, mode, depTime, arrTime, cost, time));
            }
        }
        
        // Sort edges for consistent processing
        for (List<Edge> edges : graph.values()) {
            edges.sort((a, b) -> {
                if (a.cost != b.cost) return Integer.compare(a.cost, b.cost);
                if (a.time != b.time) return Integer.compare(a.time, b.time);
                return a.dest.compareTo(b.dest);
            });
        }
        
        return graph;
    }
    
    private List<CustomerRequest> parseCustomerRequests(java.nio.file.Path requestPath) throws IOException {
        List<CustomerRequest> requests = new ArrayList<>();
        
        try (BufferedReader reader = Files.newBufferedReader(requestPath)) {
            reader.readLine(); // Skip header
            String line;
            while ((line = reader.readLine()) != null) {
                String[] parts = line.split(",");
                requests.add(new CustomerRequest(parts[0], parts[1], parts[2], parts[3], parts[4]));
            }
        }
        
        return requests;
    }
    
    private PathResult findOptimalPath(Map<String, List<Edge>> graph, String source, String destination, String criteria) {
        if (source.equals(destination)) {
            return new PathResult(); // Empty result for same source/destination
        }
        
        if ("hops".equalsIgnoreCase(criteria)) {
            return findMinHopsPath(graph, source, destination);
        } else {
            return findDijkstraPath(graph, source, destination, criteria);
        }
    }
    
    private PathResult findMinHopsPath(Map<String, List<Edge>> graph, String source, String destination) {
        Queue<PathInfo> queue = new LinkedList<>();
        Set<String> visited = new HashSet<>();
        
        queue.offer(new PathInfo(source, 0, 0, 0, null, null));
        visited.add(source);
        
        while (!queue.isEmpty()) {
            PathInfo current = queue.poll();
            
            if (current.node.equals(destination)) {
                return buildResult(current);
            }
            
            List<Edge> edges = graph.get(current.node);
            if (edges != null) {
                for (Edge edge : edges) {
                    if (!visited.contains(edge.dest)) {
                        visited.add(edge.dest);
                        PathInfo newPath = new PathInfo(edge.dest,
                            current.totalTime + edge.time,
                            current.totalCost + edge.cost,
                            current.hops + 1, current, edge);
                        queue.offer(newPath);
                    }
                }
            }
        }
        
        return new PathResult();
    }
    
    private PathResult findDijkstraPath(Map<String, List<Edge>> graph, String source, String destination, String criteria) {
        Map<String, PathInfo> best = new HashMap<>();
        Set<String> visited = new HashSet<>();
        PriorityQueue<PathInfo> pq = new PriorityQueue<>((a, b) -> {
            int primaryA = "time".equalsIgnoreCase(criteria) ? a.totalTime : a.totalCost;
            int primaryB = "time".equalsIgnoreCase(criteria) ? b.totalTime : b.totalCost;
            
            if (primaryA != primaryB) return Integer.compare(primaryA, primaryB);
            
            if ("time".equalsIgnoreCase(criteria)) {
                if (a.totalCost != b.totalCost) return Integer.compare(a.totalCost, b.totalCost);
                if (a.hops != b.hops) return Integer.compare(a.hops, b.hops);
            } else {
                if (a.totalTime != b.totalTime) return Integer.compare(a.totalTime, b.totalTime);
                if (a.hops != b.hops) return Integer.compare(a.hops, b.hops);
            }
            
            return a.node.compareTo(b.node);
        });
        
        PathInfo start = new PathInfo(source, 0, 0, 0, null, null);
        pq.offer(start);
        best.put(source, start);
        
        while (!pq.isEmpty()) {
            PathInfo current = pq.poll();
            
            if (visited.contains(current.node)) continue;
            visited.add(current.node);
            
            if (current.node.equals(destination)) {
                return buildResult(current);
            }
            
            List<Edge> edges = graph.get(current.node);
            if (edges != null) {
                for (Edge edge : edges) {
                    if (!visited.contains(edge.dest)) {
                        PathInfo newPath = new PathInfo(edge.dest,
                            current.totalTime + edge.time,
                            current.totalCost + edge.cost,
                            current.hops + 1, current, edge);
                        
                        PathInfo existing = best.get(edge.dest);
                        if (existing == null || isBetter(newPath, existing, criteria)) {
                            best.put(edge.dest, newPath);
                            pq.offer(newPath);
                        }
                    }
                }
            }
        }
        
        return new PathResult();
    }
    
    private PathResult buildResult(PathInfo pathInfo) {
        PathResult result = new PathResult();
        List<Route> routes = new ArrayList<>();
        
        PathInfo current = pathInfo;
        while (current.parent != null) {
            Edge edge = current.edge;
            routes.add(0, new Route(current.parent.node, current.node, edge.mode, edge.depTime, edge.arrTime));
            current = current.parent;
        }
        
        result.routes = routes;
        result.totalTime = pathInfo.totalTime;
        result.totalCost = pathInfo.totalCost;
        result.hops = pathInfo.hops;
        return result;
    }
    
    private String generateTravelSummary(PathResult result, String criteria) {
        try {
            String prompt = String.format("Generate a 60-word travel summary for a %s-optimized route with %d minutes travel time, %d cost, and %d connections.", 
                criteria.toLowerCase(), result.totalTime, result.totalCost, result.hops);
            
            return callHuggingFaceAPI(prompt);
        } catch (Exception e) {
            return "Summary generation failed";
        }
    }
    
    private String callHuggingFaceAPI(String prompt) throws IOException {
        URL url = new URL("https://api-inference.huggingface.co/models/microsoft/DialoGPT-medium");
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setDoOutput(true);
        
        String jsonInput = "{\"inputs\":\"" + prompt.replace("\"", "\\\"") + "\"}";
        
        try (OutputStream os = conn.getOutputStream()) {
            os.write(jsonInput.getBytes());
        }
        
        if (conn.getResponseCode() == 200) {
            try (BufferedReader reader = new BufferedReader(new java.io.InputStreamReader(conn.getInputStream()))) {
                StringBuilder response = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) {
                    response.append(line);
                }
                return extractSummaryFromResponse(response.toString());
            }
        }
        
        return "Summary generation failed";
    }
    
    private String extractSummaryFromResponse(String response) {
        if (response.contains("generated_text")) {
            int start = response.indexOf("generated_text\": \"") + 17;
            int end = response.indexOf("\"", start);
            if (start > 16 && end > start) {
                String summary = response.substring(start, end);
                return summary.length() > 60 ? summary.substring(0, 60) + "..." : summary;
            }
        }
        return "Optimal route found with specified criteria";
    }
    
    private int calculateTimeDiff(String depTime, String arrTime) {
        int depMinutes = timeToMinutes(depTime);
        int arrMinutes = timeToMinutes(arrTime);
        
        if (arrMinutes < depMinutes) {
            arrMinutes += 24 * 60; // Next day
        }
        
        return arrMinutes - depMinutes;
    }
    
    private int timeToMinutes(String time) {
        String[] parts = time.split(":");
        return Integer.parseInt(parts[0]) * 60 + Integer.parseInt(parts[1]);
    }
    
    private boolean isBetter(PathInfo a, PathInfo b, String criteria) {
        int primaryA = "time".equalsIgnoreCase(criteria) ? a.totalTime : a.totalCost;
        int primaryB = "time".equalsIgnoreCase(criteria) ? b.totalTime : b.totalCost;
        
        if (primaryA != primaryB) return primaryA < primaryB;
        
        if ("time".equalsIgnoreCase(criteria)) {
            if (a.totalCost != b.totalCost) return a.totalCost < b.totalCost;
            if (a.hops != b.hops) return a.hops < b.hops;
        } else {
            if (a.totalTime != b.totalTime) return a.totalTime < b.totalTime;
            if (a.hops != b.hops) return a.hops < b.hops;
        }
        
        return a.node.compareTo(b.node) < 0;
    }
    
    private int getValueByCriteria(PathResult result, String criteria) {
        if (result.routes.isEmpty()) return 0;
        
        switch (criteria.toLowerCase()) {
            case "time": return result.totalTime;
            case "cost": return result.totalCost;
            case "hops": return result.hops;
            default: return 0;
        }
    }
    
    static class CustomerRequest {
        String requestId;
        String customerName;
        String source;
        String destination;
        String criteria;
        
        CustomerRequest(String requestId, String customerName, String source, String destination, String criteria) {
            this.requestId = requestId;
            this.customerName = customerName;
            this.source = source;
            this.destination = destination;
            this.criteria = criteria;
        }
    }
    
    static class PathInfo {
        String node;
        int totalTime;
        int totalCost;
        int hops;
        PathInfo parent;
        Edge edge;
        
        PathInfo(String node, int totalTime, int totalCost, int hops, PathInfo parent, Edge edge) {
            this.node = node;
            this.totalTime = totalTime;
            this.totalCost = totalCost;
            this.hops = hops;
            this.parent = parent;
            this.edge = edge;
        }
    }
}
