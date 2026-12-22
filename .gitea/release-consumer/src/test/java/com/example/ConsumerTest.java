package com.example;

import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import java.util.Properties;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ConsumerTest
{
   @Test void loadsPublishedArtifacts() throws Exception
   {
      assertTrue(QInstance.class.getProtectionDomain().getCodeSource().getLocation()
         .getPath().endsWith("/qqq-backend-core/4.3.1/qqq-backend-core-4.3.1.jar"));
      Class<?> type = Class.forName("com.kingsrook.qbits.backups.BackupsQBitProducer");
      var source = type.getProtectionDomain().getCodeSource().getLocation();
      assertTrue(source.getPath().endsWith("/qbit-backups/0.1.0/qbit-backups-0.1.0.jar"));
      try(JarFile jar = new JarFile(new java.io.File(source.toURI())))
      {
         var props = new Properties();
         try(var input = jar.getInputStream(jar.getJarEntry("META-INF/maven/com.kingsrook.qbits/qbit-backups/pom.properties")))
         {
            props.load(input);
         }
         assertEquals("com.kingsrook.qbits", props.getProperty("groupId"));
         assertEquals("qbit-backups", props.getProperty("artifactId"));
         assertEquals("0.1.0", props.getProperty("version"));
      }
   }

   @Test void publishedRuntimeVersion() throws Exception
   {
      var metadata = new com.kingsrook.qbits.backups.BackupsQBitProducer().getQBitMetaData();
      assertEquals("0.1.0", metadata.getVersion());
   }
}
