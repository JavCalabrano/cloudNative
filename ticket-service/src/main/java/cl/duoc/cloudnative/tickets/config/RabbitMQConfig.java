package cl.duoc.cloudnative.tickets.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuración de mensajería asíncrona con RabbitMQ.
 * Declara dos colas duraderas (persisten ante reinicios del broker):
 *  - {@link #QUEUE_TICKETS}: cola principal para tickets válidos pendientes de persistir en Oracle.
 *  - {@link #QUEUE_ERRORS}: cola de errores para aislar tickets fallidos o inválidos.
 */
@Configuration
public class RabbitMQConfig {

    /** Cola 1: mensajes válidos generados por las operaciones de tickets. */
    public static final String QUEUE_TICKETS = "cola.tickets.procesar";

    /** Cola 2: mensajes con errores de validación o fallos al persistir en Oracle. */
    public static final String QUEUE_ERRORS  = "cola.tickets.errores";

    /** Declara la cola principal como durable (true). */
    @Bean
    public Queue ticketsQueue() {
        return new Queue(QUEUE_TICKETS, true);
    }

    /** Declara la cola de errores como durable (true). */
    @Bean
    public Queue errorsQueue() {
        return new Queue(QUEUE_ERRORS, true);
    }

    /** Serializa y deserializa automáticamente los payloads Java a formato JSON. */
    @Bean
    public MessageConverter jsonMessageConverter(ObjectMapper objectMapper) {
        return new Jackson2JsonMessageConverter(objectMapper);
    }

    /** Template principal usado por TicketService para publicar y consumir mensajes JSON. */
    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter converter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(converter);
        return template;
    }
}