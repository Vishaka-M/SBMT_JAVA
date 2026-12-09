package in.sbmt.transport;
import jakarta.persistence.*;
import java.time.Instant;
@Entity @Table(name="bookings") public class Booking {
 @Id @Column(length=40) public String shipmentId;
 @Column(nullable=false,length=100) public String customerName;
 @Column(nullable=false,length=30) public String customerPhone;
 @Column(length=150) public String customerEmail;
 @Column(nullable=false,length=12000) public String payload;
 @Column(nullable=false,length=40) public String status="Pending";
 @Column(nullable=false) public Instant createdAt=Instant.now();
 protected Booking(){} 
 public Booking(String id,String name,String phone,String email,String json){shipmentId=id;customerName=name;customerPhone=phone;customerEmail=email;payload=json;}
}
