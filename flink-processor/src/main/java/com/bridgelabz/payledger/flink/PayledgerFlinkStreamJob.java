package com.bridgelabz.payledger.flink;

import org.apache.flink.api.common.eventtime.WatermarkStrategy;
import org.apache.flink.api.common.serialization.SimpleStringSchema;
import org.apache.flink.connector.kafka.sink.KafkaRecordSerializationSchema;
import org.apache.flink.connector.kafka.sink.KafkaSink;
import org.apache.flink.connector.kafka.source.KafkaSource;
import org.apache.flink.connector.kafka.source.enumerator.initializer.OffsetsInitializer;
import org.apache.flink.streaming.api.datastream.DataStream;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;

/**
 * Apache Flink streaming job consuming PayLedger transfer/CDC events from Kafka
 * and emitting real-time risk/alert events to {@code payledger.flink.alerts}.
 */
public class PayledgerFlinkStreamJob {

    public static void main(String[] args) throws Exception {
        String bootstrapServers = System.getenv().getOrDefault("KAFKA_BOOTSTRAP_SERVERS", "localhost:9092");

        StreamExecutionEnvironment env = StreamExecutionEnvironment.getExecutionEnvironment();

        KafkaSource<String> source = KafkaSource.<String>builder()
                .setBootstrapServers(bootstrapServers)
                .setTopics("payledger.transfer-events", "payledger.payment-events")
                .setGroupId("payledger-flink-risk-stream")
                .setStartingOffsets(OffsetsInitializer.latest())
                .setValueOnlyDeserializer(new SimpleStringSchema())
                .build();

        KafkaSink<String> alertSink = KafkaSink.<String>builder()
                .setBootstrapServers(bootstrapServers)
                .setRecordSerializer(KafkaRecordSerializationSchema.builder()
                        .setTopic("payledger.flink.alerts")
                        .setValueSerializationSchema(new SimpleStringSchema())
                        .build())
                .build();

        DataStream<String> events = env.fromSource(source, WatermarkStrategy.noWatermarks(), "PayLedgerKafkaEvents");
        events.map(payload -> "{\"processedBy\":\"flink-stream\",\"event\":" + payload + "}")
                .sinkTo(alertSink);

        env.execute("PayLedger Real-Time Stream Processor");
    }
}
