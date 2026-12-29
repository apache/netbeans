/*
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements.  See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership.  The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *   http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.netbeans.modules.j2ee.persistence.spi.jpql;

import java.util.ArrayList;
import java.util.List;
import org.eclipse.persistence.jpa.jpql.JPQLQueryProblem;
import org.eclipse.persistence.jpa.jpql.JPQLQueryProblemMessages;
import org.eclipse.persistence.jpa.jpql.parser.DefaultJPQLGrammar;
import org.eclipse.persistence.jpa.jpql.parser.JPQLExpression;
import org.eclipse.persistence.jpa.jpql.parser.JPQLGrammar;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class JPQLQueryHelperTest {

    @Test
    public void testInputParameterInSetClause() {
        assertProblems("UPDATE Test SET id = :id1 WHERE id = :id2");
        assertProblems("UPDATE Test t SET t.id = ?1, t.name = ?2 WHERE t.id = ?3");
        assertProblems("UPDATE Test t SET t.id = t.id + :delta");
    }

    @Test
    public void testInputParameterInWhereAndHavingClause() {
        assertProblems("SELECT t FROM Test t WHERE t.id = :id");
        assertProblems("SELECT t.name FROM Test t GROUP BY t.name HAVING COUNT(t) > :count");
    }

    @Test
    public void testInputParameterInSelectClause() {
        assertProblems("SELECT :id FROM Test t",
                JPQLQueryProblemMessages.InputParameter_WrongClauseDeclaration);
    }

    private static void assertProblems(String query, String... expectedKeys) {
        JPQLGrammar grammar = DefaultJPQLGrammar.instance();
        List<JPQLQueryProblem> problems = new ArrayList<>();
        new JPQLQueryHelper(grammar).validateGrammar(new JPQLExpression(query, grammar, true), problems);

        List<String> keys = new ArrayList<>();
        for (JPQLQueryProblem problem : problems) {
            keys.add(problem.getMessageKey());
        }
        assertEquals(query, List.of(expectedKeys), keys);
    }
}
